#!/usr/bin/env python3
"""
Herramienta interna: datos económicos desde el archivo «Precios Barbaro Files - 2026».

NO es la importación para usuarios finales. Lee el Excel (fórmulas y valores, sin ejecutar macros),
empareja cada bloque con un producto del catálogo, separa proveedores de conceptos (tela, flete,
emplaye…) y produce:

  plan    -> plan.json + reporte.md   (simulación: no toca ninguna base de datos)
  sql     -> aplicar.sql              (script idempotente para revisar; esta herramienta NUNCA lo ejecuta)

Uso:
  python scripts/excel_economics.py plan  "Precios Barbaro Files - 2026.xlsx" --out build/economia \
         [--catalog data/catalog] [--products productos.json]
  python scripts/excel_economics.py sql   build/economia/plan.json --out build/economia/aplicar.sql

--products: exportación JSON de GET /api/v1/products (una o varias páginas: {"content":[...]} o lista),
            sólo para indicar en el reporte qué códigos existen ya en la base destino.

Reglas (ver docs/CARGA_ECONOMICA_EXCEL.md):
  * Nombres de persona -> proveedor (presupuesto). Nunca se crean proveedores «Tela», «Flete», «Emplaye»…
  * Flete / Emplaye / Empaque -> costos del producto; «Flete y emplaye» -> importe combinado sin dividir.
  * Tela/Piel/Sunbrella/Vivo -> material con cantidad (p. ej. =500*10 -> 10 m × $500).
  * Material, Bona, Herrajes, Patas, Inox, Mosaico, Laca… -> concepto de costo sin proveedor.
  * Precio numérico -> precio establecido (fuente FILE). Precio =costo*1.3 -> precio automático 30 %.
  * Todo queda «pendiente de validar» con referencia a hoja y fila.
"""
from __future__ import annotations

import argparse
import collections
import json
import re
import sys
import unicodedata
from decimal import Decimal, InvalidOperation, ROUND_HALF_UP
from pathlib import Path

SHEET_CAT = {"Sofás": "SOF", "Sillones de Acento": "SAC", "Bancas": "BAN", "Taburetes": "TAB", "Sillas": "SIL", "Banco": "BCO",
             "Espejos": "ESP", "Pedestales y totems": "PED", "Mesas de centro": "MCE", "Mesas laterales": "MLA", "Comedores": "COM",
             "Credenzas": "CRE", "Camas": "CAM", "Escritorios": "ESC"}

# Filas con varias presentaciones o precio distinto al catálogo, revisadas a mano: (hoja, código, fragmento de modelo/medidas) -> producto
MANUAL_MATCH = {
    ("Sofás", "017", "ESQUINERO"): "SOF-MOD-017-ESQ",
    ("Sofás", "017", "CENTRAL"): "SOF-MOD-017-CEN",
    ("Credenzas", "CREDENZA 001", "2.00"): "CRE-001-200",
    ("Credenzas", "CREDENZA 001", "3.00"): "CRE-001-300",
    ("Camas", "CAMA 002", "QUEEN"): "CAM-002-QUEEN",
    ("Camas", "CAMA 003", "QUEEN"): "CAM-003-QUEEN",
}

FABRICS = [  # (palabra clave, material, tipo de material)
    ("sunbrella", "Tela Sunbrella · precio base", "Tela premium"),
    ("piel", "Piel · precio base", "Piel"),
    ("vivo", "Tela para vivos", "Tela estándar"),
    ("tela", "Tela estándar · precio base", "Tela estándar"),
]
MATERIAL_CONCEPTS = [  # (prefijo, concepto, escalado)
    ("material laca", "Laca", "LINEAR"), ("material", "Insumos varios", "LINEAR"), ("bona", "Acabado Bona", "LINEAR"),
    ("herrajes", "Herrajes", "FIXED"), ("patas", "Patas", "FIXED"), ("inox", "Acero inoxidable", "LINEAR"),
    ("mosaico", "Mosaico", "AREA"), ("marmoles", "Mármol", "AREA"),
]
# Comercios (no personas) que aparecen como concepto: se reportan como posibles proveedores, no se crean.
BUSINESS_HINTS = {"marmoles verona": "Mármoles Verona"}
QUALIFIER = re.compile(r"^(?P<name>.*?)(?P<q>\s*(\+|\(|c/|-\s|incluye|piel|tapicer|nogal|\brm\b).*)?$", re.I)

TWO = Decimal("0.01")
FOUR = Decimal("0.0001")


def D(v) -> Decimal | None:
    if v is None or v == "":
        return None
    try:
        return Decimal(str(v).replace(",", "").replace("$", "").strip())
    except InvalidOperation:
        return None


def money(v) -> str:
    return "—" if v is None else f"${Decimal(v):,.2f}"


def norm(t: str) -> str:
    t = unicodedata.normalize("NFD", t or "")
    return re.sub(r"\s+", " ", "".join(c for c in t if unicodedata.category(c) != "Mn")).strip().lower()


def clean(t) -> str:
    return re.sub(r"\s+", " ", str(t or "")).strip()


# ------------------------------------------------------------------------------------------- lectura
def read_workbook(path: Path):
    import openpyxl  # sólo lectura; keep_vba=False: las macros nunca se cargan ni ejecutan
    wf = openpyxl.load_workbook(path, data_only=False, read_only=False, keep_vba=False)
    wv = openpyxl.load_workbook(path, data_only=True, read_only=False, keep_vba=False)
    sheets = {}
    for ws in wf.worksheets:
        vs = wv[ws.title]
        cells = {}
        for row in ws.iter_rows():
            for c in row:
                if c.value in (None, ""):
                    continue
                f = c.value
                v = vs[c.coordinate].value
                cells[(c.row, c.column)] = {"coord": c.coordinate, "formula": f if isinstance(f, str) and f.startswith("=") else None,
                                            "value": v if not (isinstance(f, str) and f.startswith("=")) else v, "raw": f}
        sheets[ws.title] = {"cells": cells, "max_row": ws.max_row}
    return sheets


def detect_header(cells):
    """Fila de encabezados: la que contiene «Proveedor»; mapea columnas por texto."""
    for (r, c), x in sorted(cells.items()):
        if isinstance(x["raw"], str) and norm(x["raw"]) == "proveedor":
            H = {}
            for (r2, c2), y in cells.items():
                if r2 != r or not isinstance(y["raw"], str):
                    continue
                t = norm(y["raw"])
                if t.startswith("articulo"): H["article"] = c2
                elif t.startswith("codigo"): H["code"] = c2
                elif t.startswith("modelo"): H["model"] = c2
                elif t.startswith("material") or t.startswith("descrip"): H["desc"] = c2
                elif t.startswith("medidas"): H["dims"] = c2
                elif t.startswith("precio unitario"): H["price"] = c2
                elif t in ("*1.5", "1.5") or re.fullmatch(r"\*?\d(\.\d+)?", t): H["suggested"] = c2; H["factor"] = D(t.lstrip("*"))
                elif t == "proveedor": H["supplier"] = c2
                elif t.startswith("precio proveedor"): H["amount"] = c2
                elif t.startswith("costo unitario"): H["cost"] = c2
                elif t.startswith("ganancia"): H["profit"] = c2
            return r, H
    return None, None


def extract(sheets, file_name):
    blocks, issues = [], []
    for sheet, data in sheets.items():
        cells = data["cells"]
        hr, H = detect_header(cells)
        if not hr or "code" not in H or "supplier" not in H:
            issues.append({"sheet": sheet, "row": None, "code": None, "reason": "No se encontró la fila de encabezados (Código / Proveedor)."})
            continue
        get = lambda r, k: cells.get((r, H[k])) if k in H else None
        val = lambda r, k: (get(r, k) or {}).get("value")
        starts = [r for r in range(hr + 1, data["max_row"] + 1) if get(r, "code")]
        for i, r in enumerate(starts):
            nxt = starts[i + 1] if i + 1 < len(starts) else data["max_row"] + 1
            end = nxt - 1
            cost_cell = get(r, "cost")
            m = re.match(r"=SUM\([A-Z]+(\d+):[A-Z]+(\d+)\)", (cost_cell or {}).get("formula") or "", re.I)
            if m:
                end = min(int(m.group(2)), nxt - 1)
            known_cols = {v for k, v in H.items() if k != "factor"}
            notes = [clean(x["raw"]) for (rr, cc), x in cells.items() if r <= rr <= end and cc not in known_cols
                     and isinstance(x["raw"], str) and not x["raw"].startswith("=") and cc > H.get("profit", H.get("cost", 0))]
            comps = []
            for rr in range(r, end + 1):
                lab, amt = get(rr, "supplier"), get(rr, "amount")
                if not lab and not amt:
                    continue
                comps.append({"row": rr, "label": clean(lab["raw"]) if lab else "", "formula": amt["formula"] if amt else None,
                              "amount": format(D(amt["value"]).quantize(FOUR, ROUND_HALF_UP).normalize(), "f") if amt and D(amt["value"]) is not None else None,
                              "cell": amt["coord"] if amt else (lab["coord"] if lab else None)})
            price = get(r, "price")
            blocks.append({
                "sheet": sheet, "category": SHEET_CAT.get(sheet), "row": r, "rows": [r, end], "file": file_name,
                "code": clean(val(r, "code")), "article": clean(val(r, "article")), "model": clean(val(r, "model")),
                "desc": clean(val(r, "desc")), "dims": clean(val(r, "dims")),
                "price": {"cell": price["coord"], "formula": price["formula"], "value": str(D(price["value"])) if D(price["value"]) is not None else None} if price else None,
                "cost": {"cell": cost_cell["coord"], "formula": cost_cell["formula"], "value": str(D(cost_cell["value"])) if D(cost_cell["value"]) is not None else None} if cost_cell else None,
                "suggested": str(D(val(r, "suggested"))) if D(val(r, "suggested")) is not None else None, "factor": str(H.get("factor") or ""),
                "profit": str(D(val(r, "profit"))) if D(val(r, "profit")) is not None else None,
                "components": comps, "notes": notes,
            })
    return blocks, issues


# ------------------------------------------------------------------------------------------- clasificación
def factors(formula):
    m = re.fullmatch(r"=\s*(\d*\.?\d+)\s*\*\s*(\d*\.?\d+)\s*", formula or "")
    return (Decimal(m.group(1)), Decimal(m.group(2))) if m else None


def classify(c, block_ref):
    """Devuelve dict con kind: FREIGHT | PACKAGING | LOGISTICS | FABRIC | MATERIAL | MANUFACTURING | SUPPLIER | NOTE | UNKNOWN."""
    lab = c["label"]
    n = norm(lab)
    amount = D(c["amount"])
    if not n:
        return {"kind": "UNKNOWN", "reason": "Importe sin concepto"}
    if re.match(r"^(flete|felte)\s+y\s+(emplaye|empaque|embalaje)", n):
        return {"kind": "LOGISTICS"}
    if re.match(r"^(flete|felte)\b", n):
        return {"kind": "FREIGHT"}
    if re.match(r"^(emplaye|empaque|embalaje)\b", n):
        return {"kind": "PACKAGING"}
    if n.startswith("y "):
        return {"kind": "NOTE"}
    if n.startswith("mano de obra"):
        return {"kind": "MANUFACTURING", "concept": "Mano de obra", "scaling": "LINEAR"}
    for key, name in BUSINESS_HINTS.items():
        if n.startswith(key):
            return {"kind": "MATERIAL", "concept": f"Mármol ({name})", "scaling": "AREA", "business": name}
    for key, concept, scaling in MATERIAL_CONCEPTS:
        if n.startswith(key):
            out = {"kind": "MATERIAL", "concept": concept, "scaling": scaling, "quantity": Decimal(1), "unit": amount}
            f = factors(c["formula"])
            q = re.search(r"(\d+(?:\.\d+)?)\s*(cajas?|pzas?|piezas?)", n)
            if f and q and Decimal(q.group(1)) in f:
                qty = Decimal(q.group(1))
                unit = f[0] if f[1] == qty else f[1]
                out.update(quantity=qty, unit=unit, concept=f"{concept} ({qty} {q.group(2)})")
            return out
    supplier_like = QUALIFIER.match(lab)
    name = clean(supplier_like.group("name")) if supplier_like else lab
    qualifier = clean(supplier_like.group("q")) if supplier_like and supplier_like.group("q") else ""
    for key, mat, typ in FABRICS:
        if n.startswith(key) or (n.startswith("tela") and key in n):
            q = re.search(r"(\d*\.?\d+)", re.sub(r"^\D*", "", n))
            qty = Decimal(q.group(1)) if q else None
            unit = None
            f = factors(c["formula"])
            if f:
                if qty is not None and qty in f:
                    unit = f[0] if f[1] == qty else f[1]
                elif qty is None:
                    qty, unit = (f[0], f[1]) if f[1] >= f[0] else (f[1], f[0])
            elif qty and amount is not None and qty > 0:
                u = (amount / qty)
                unit = u.quantize(TWO) if u == u.quantize(TWO) else None
            return {"kind": "FABRIC", "material": mat, "type": typ, "quantity": qty, "unit": unit}
    if re.fullmatch(r"[a-záéíóúñ]+( [a-záéíóúñ]+)?", norm(name)) and len(name) >= 3:
        note = qualifier.strip(" ()+-") if qualifier else ""
        return {"kind": "SUPPLIER", "supplier": " ".join(w[:1].upper() + w[1:] for w in name.split()), "note": note or None,
                "leather": "piel" in norm(note)}
    return {"kind": "UNKNOWN", "reason": f"Concepto no reconocido «{lab}»"}


# ------------------------------------------------------------------------------------------- emparejamiento
def load_catalog(cat_dir: Path):
    prods = json.load(open(cat_dir / "catalog-products.json", encoding="utf-8"))["products"]
    refs = json.load(open(cat_dir / "catalog-price-references.json", encoding="utf-8"))["references"]
    by_cat, refs_by = collections.defaultdict(list), collections.defaultdict(list)
    for p in prods:
        by_cat[p["category_code"]].append(p)
    for r in refs:
        refs_by[r["product_code"]].append(r)
    return by_cat, refs_by


def match(b, by_cat, refs_by):
    n = re.search(r"(\d{3})(\.[A-Z])?", b["code"])
    if not n or not b["category"]:
        return None, [], "Código no reconocible"
    cands = [p for p in by_cat[b["category"]] if re.search(r"\b" + n.group(1) + r"\b", p.get("original_catalog_code") or "")]
    codes = [p["code"] for p in cands]
    for (sh, c, frag), pc in MANUAL_MATCH.items():
        if b["sheet"] == sh and b["code"] == c and (frag in b["model"].upper() or frag in b["dims"].upper()):
            return pc, codes, "Emparejamiento revisado manualmente"
    price = D((b["price"] or {}).get("value"))
    if price:
        hit = sorted({p["code"] for p in cands for r in refs_by[p["code"]] if r["reference_price_mxn"] is not None and abs(Decimal(str(r["reference_price_mxn"])) - price) < Decimal("0.5")})
        if len(hit) == 1:
            return hit[0], codes, "Código y precio de catálogo"
    if b["model"]:
        hit = [p["code"] for p in cands if norm(b["model"]) and norm(b["model"]) in norm(p.get("presentation_label") or "")]
        if len(hit) == 1:
            return hit[0], codes, "Código y presentación"
    if len(cands) == 1:
        return cands[0]["code"], codes, "Código (única presentación)"
    return None, codes, "Varias presentaciones posibles" if cands else "Sin producto con ese código en el catálogo"


# ------------------------------------------------------------------------------------------- plan
def build_plan(blocks, by_cat, refs_by, existing):
    entries, issues = [], []
    fabric_prices = collections.defaultdict(collections.Counter)
    for b in blocks:
        for c in b["components"]:
            k = classify(c, b)
            c["_k"] = k
            if k["kind"] == "FABRIC" and k.get("unit"):
                fabric_prices[k["material"]][k["unit"]] += 1
    ref_price = {m: cnt.most_common(1)[0][0] for m, cnt in fabric_prices.items()}

    for b in blocks:
        where = f'{b["sheet"]} filas {b["rows"][0]}-{b["rows"][1]}'
        e = {"sheet": b["sheet"], "row": b["row"], "rows": b["rows"], "sheetCode": b["code"], "desc": (b["model"] + " " + b["desc"]).strip()[:120],
             "dims": b["dims"], "checks": [], "materials": [], "costItems": [], "status": "READY"}
        code, cands, how = match(b, by_cat, refs_by)
        e.update(code=code, candidates=cands, matchMethod=how)
        e["existsInTarget"] = None if existing is None else (code in existing)

        def issue(reason, row=None, severity="CONFLICT"):
            issues.append({"sheet": b["sheet"], "row": row or b["row"], "code": code or b["code"], "reason": reason, "severity": severity})
            e["checks"].append(reason)

        price = b["price"] or {}
        pv = D(price.get("value"))
        pf = price.get("formula") or ""
        mk = re.fullmatch(r"=\s*[A-Z]+\d+\s*\*\s*(\d*\.?\d+)", pf)
        if mk and pv and pv > 0:
            e["price"] = {"method": "AUTOMATIC", "markupStrategy": "MARKUP_ON_COST", "markupPercent": str(((Decimal(mk.group(1)) - 1) * 100).quantize(Decimal("0.0001"))),
                          "source": f'{price["cell"]} {pf}'}
        elif pv and pv > 0 and not pf:
            e["price"] = {"method": "MANUAL", "manualPrice": str(pv.quantize(TWO)), "source": price["cell"]}
        else:
            e["price"] = {"method": None}
            issue("Sin precio de venta en el archivo.", severity="INCOMPLETE")
        factor = D(b.get("factor")) or Decimal("1.5")
        e["suggestedMarkup"] = {"markupStrategy": "MARKUP_ON_COST", "markupPercent": str(((factor - 1) * 100).quantize(Decimal("0.0001")))}

        freight = packaging = logistics = Decimal(0)
        total = Decimal(0)
        any_cost = False
        for c in b["components"]:
            k, amt = c["_k"], D(c["amount"])
            src = f'xlsx:{b["file"]}#{b["sheet"]}!R{c["row"]}'
            trace = {"row": c["row"], "label": c["label"], "formula": c["formula"], "value": c["amount"]}
            if amt is not None:
                total += amt
                any_cost = True
            kind = k["kind"]
            if kind in ("FREIGHT", "PACKAGING", "LOGISTICS"):
                if amt is None:
                    issue(f"«{c['label']}» sin importe.", c["row"], "INCOMPLETE")
                    continue
                if kind == "FREIGHT": freight += amt
                elif kind == "PACKAGING": packaging += amt
                else: logistics += amt
            elif kind == "FABRIC":
                qty, unit, ref = k.get("quantity"), k.get("unit"), ref_price.get(k["material"])
                line = {"material": k["material"], "type": k["type"], "unit": "ML", "trace": trace, "sourceReference": src}
                if qty and unit and amt is not None and (qty * unit).quantize(TWO) == amt.quantize(TWO) and ref == unit:
                    line.update(mode="AUTOMATIC", quantity=str(qty), unitPrice=str(unit), amount=str(amt))
                else:
                    line.update(mode="MANUAL", quantity=str(qty) if qty else None, unitPrice=str(unit) if unit else None, amount=str(amt) if amt is not None else None)
                    if qty and unit and ref and unit != ref:
                        line["note"] = f"Precio por metro {money(unit)} distinto al de referencia {money(ref)}: se registra como importe del mueble."
                    if amt is None:
                        issue(f"«{c['label']}» sin importe.", c["row"], "INCOMPLETE")
                e["materials"].append(line)
            elif kind in ("MATERIAL", "MANUFACTURING"):
                qty = k.get("quantity") or Decimal(1)
                unit = k.get("unit") if k.get("unit") is not None else amt
                e["costItems"].append({"concept": k["concept"], "supplier": None, "costType": "MATERIAL" if kind == "MATERIAL" else "MANUFACTURING",
                                       "amount": str(unit) if unit is not None else None, "quantity": str(qty), "scaling": k["scaling"],
                                       "sourceReference": src, "notes": k.get("business") and f"Comercio: {k['business']} (no se registró como proveedor)", "trace": trace})
                if amt is None:
                    issue(f"«{c['label']}» sin importe.", c["row"], "INCOMPLETE")
            elif kind == "SUPPLIER":
                e["costItems"].append({"concept": "Presupuesto de proveedor" + (" (incluye piel)" if k.get("leather") else ""), "supplier": k["supplier"],
                                       "costType": "SUPPLIER_BUDGET", "amount": str(amt) if amt is not None else None, "quantity": "1", "scaling": "LINEAR",
                                       "sourceReference": src, "notes": f"Concepto en el archivo: «{c['label']}»" if k.get("note") else None, "trace": trace})
                if amt is None:
                    issue(f"Presupuesto de {k['supplier']} sin importe.", c["row"], "INCOMPLETE")
            elif kind == "NOTE":
                prev = e["costItems"][-1] if e["costItems"] else None
                if prev and amt is None:
                    prev["notes"] = ((prev["notes"] + " · ") if prev["notes"] else "") + f"Incluye {c['label'][2:].strip()}"
                else:
                    issue(f"Renglón «{c['label']}» no asociable a un concepto.", c["row"])
            else:
                e["costItems"].append({"concept": "Concepto sin identificar", "supplier": None, "costType": "OTHER", "amount": str(amt) if amt is not None else None,
                                       "quantity": "1", "scaling": "MANUAL", "sourceReference": src, "notes": k.get("reason"), "trace": trace})
                issue(k.get("reason", "Concepto no reconocido"), c["row"])
        e["materials"] = merge_materials(e["materials"])
        e["logistics"] = {"freight": str(freight), "packaging": str(packaging), "combined": str(logistics)}
        e["costMethod"] = "MIXED" if e["materials"] and any(m["mode"] == "AUTOMATIC" for m in e["materials"]) and e["costItems"] else ("MANUAL" if any_cost else None)
        e["totalCost"] = str(total) if any_cost else None
        e["economicSource"] = f'{b["file"]} · {where}'
        # verificaciones contra los valores del archivo
        cv = D((b["cost"] or {}).get("value"))
        if any_cost and cv is not None and cv.quantize(TWO, ROUND_HALF_UP) != total.quantize(TWO, ROUND_HALF_UP):
            issue(f"La suma del desglose ({money(total)}) no coincide con el costo unitario del archivo ({money(cv)}).")
        if any_cost and b.get("suggested") and D(b["suggested"]) is not None and D(b["suggested"]).quantize(TWO) != (total * factor).quantize(TWO, ROUND_HALF_UP):
            issue(f"Precio sugerido del archivo {money(b['suggested'])} distinto a costo × {factor} = {money(total * factor)}.", severity="WARNING")
        if not any_cost:
            issue("Sin costos en el archivo (pendiente de cotizar).", severity="INCOMPLETE")
        if code and e["price"].get("method") == "MANUAL":
            cat_prices = [Decimal(str(r["reference_price_mxn"])) for r in refs_by[code] if r["reference_price_mxn"] is not None]
            if cat_prices and Decimal(e["price"]["manualPrice"]) not in [p.quantize(TWO) for p in cat_prices]:
                issue(f"Precio del archivo {money(e['price']['manualPrice'])} distinto al del catálogo ({', '.join(money(p) for p in cat_prices)}).", severity="WARNING")
        if e["price"].get("method") == "MANUAL" and any_cost and Decimal(e["price"]["manualPrice"]) < total:
            issue(f"El precio establecido ({money(e['price']['manualPrice'])}) es menor al costo ({money(total)}).")
        if b["notes"]:
            e["fileNotes"] = b["notes"]
        if not code:
            e["status"] = "UNMATCHED"
            issues.append({"sheet": b["sheet"], "row": b["row"], "code": b["code"], "reason": f"{how}: {', '.join(cands) or 'sin candidatos'}", "severity": "UNMATCHED"})
        elif any(i["row"] in range(b["rows"][0], b["rows"][1] + 1) and i["severity"] == "CONFLICT" and i["sheet"] == b["sheet"] for i in issues):
            e["status"] = "CONFLICT"
        elif not any_cost or e["price"].get("method") is None or any(x.get("amount") is None for x in e["costItems"] + e["materials"]):
            e["status"] = "INCOMPLETE"
        entries.append(e)

    # una fila por producto: las demás son variantes (otra tela/piel/medida) que no se aplican automáticamente
    by_code = collections.defaultdict(list)
    for e in entries:
        if e["code"]:
            by_code[e["code"]].append(e)
    for code, es in by_code.items():
        if len(es) > 1:
            es.sort(key=lambda x: (x["status"] != "READY", Decimal(x["price"].get("manualPrice") or "0")))
            for v in es[1:]:
                v["status"] = "VARIANT"
                v["checks"].append(f"Otra presentación del mismo producto ({es[0]['sheet']} fila {es[0]['row']} se toma como base).")
                issues.append({"sheet": v["sheet"], "row": v["row"], "code": code, "reason": "Variante con otro precio/costo: requiere decidir presentación; no se aplica.", "severity": "VARIANT"})
    return entries, issues, {k: str(v) for k, v in ref_price.items()}


def merge_materials(lines):
    """Un material sólo puede aparecer una vez por producto: se suman cantidades (si ambas se calculan) o importes."""
    out = {}
    for m in lines:
        cur = out.get(m["material"])
        if not cur:
            out[m["material"]] = {**m, "traces": [m["trace"]]}
            continue
        cur["traces"].append(m["trace"])
        if cur["mode"] == m["mode"] == "AUTOMATIC" and cur["unitPrice"] == m["unitPrice"]:
            cur["quantity"] = str(Decimal(cur["quantity"]) + Decimal(m["quantity"]))
            cur["amount"] = str(Decimal(cur["amount"]) + Decimal(m["amount"]))
        else:
            amounts = [cur.get("amount"), m.get("amount")]
            cur.update(mode="MANUAL", quantity=None, unitPrice=None,
                       amount=None if None in amounts else str(Decimal(amounts[0]) + Decimal(amounts[1])),
                       note=((cur.get("note") + " · ") if cur.get("note") else "") + "Varias líneas del archivo sumadas en un importe.")
    return list(out.values())


def supplier_report(entries):
    names = collections.Counter(ci["supplier"] for e in entries for ci in e["costItems"] if ci["supplier"])
    keys = sorted(names)
    dups = []
    for i, a in enumerate(keys):
        for b in keys[i + 1:]:
            na, nb = norm(a), norm(b)
            if na != nb and len(min(na, nb, key=len)) >= 3 and (na.startswith(nb[:3]) and (nb.startswith(na) or na.startswith(nb) or na[:3] == nb[:3])):
                dups.append((a, b))
    return names, dups


def write_report(out: Path, src: str, entries, issues, ref_price, existing):
    names, dups = supplier_report(entries)
    st = collections.Counter(e["status"] for e in entries)
    L = [f"# Reporte de datos económicos — {src}", "",
         "Simulación (dry-run): no se modificó ninguna base de datos. Todos los importes quedan **pendientes de validar** con referencia a hoja y fila.", "",
         "## Resumen", "",
         f"- Bloques de producto leídos: **{len(entries)}**",
         f"- Listos para aplicar: **{st['READY']}** · con conflicto: **{st['CONFLICT']}** · incompletos: **{st['INCOMPLETE']}** · variantes no aplicadas: **{st['VARIANT']}** · sin producto: **{st['UNMATCHED']}**",
         f"- Costo manual: {sum(1 for e in entries if e['costMethod'] == 'MANUAL')} · mixto (presupuestos + tela calculada): {sum(1 for e in entries if e['costMethod'] == 'MIXED')}",
         f"- Precio establecido (del archivo): {sum(1 for e in entries if e['price'].get('method') == 'MANUAL')} · precio automático (fórmula costo × factor): {sum(1 for e in entries if e['price'].get('method') == 'AUTOMATIC')}",
         ]
    if existing is not None:
        L.append(f"- Productos emparejados que existen en la base destino: {sum(1 for e in entries if e['existsInTarget'])} de {sum(1 for e in entries if e['code'])}")
    L += ["", "## Proveedores identificados", "", "Sólo se registra el nombre comercial tal como aparece; teléfono, RFC, dirección y especialidad quedan vacíos.", "",
          "| Proveedor | Presupuestos |", "|---|---:|"] + [f"| {n} | {c} |" for n, c in sorted(names.items())]
    if dups:
        L += ["", "**Posibles duplicados (no se fusionaron):** " + "; ".join(f"«{a}» / «{b}»" for a, b in dups)]
    L += ["", "## Materiales y precios de referencia", "",
          "| Material | Precio por metro observado (más frecuente) | Líneas calculadas | Líneas con importe manual |", "|---|---:|---:|---:|"]
    mats = collections.defaultdict(lambda: [0, 0])
    for e in entries:
        for m in e["materials"]:
            mats[m["material"]][0 if m["mode"] == "AUTOMATIC" else 1] += 1
    for m, (a, b) in sorted(mats.items()):
        L.append(f"| {m} | {money(ref_price.get(m))} (referencia del archivo, por confirmar) | {a} | {b} |")
    concepts = collections.Counter(ci["concept"] for e in entries for ci in e["costItems"] if not ci["supplier"])
    L += ["", "Conceptos de costo sin proveedor: " + ", ".join(f"{k} ({v})" for k, v in sorted(concepts.items()))]
    L += ["", "## Emparejamiento", "", "| Hoja | Fila | Código hoja | Producto | Método | Costo | Precio | Estado |", "|---|---:|---|---|---|---:|---:|---|"]
    for e in entries:
        p = e["price"]
        ptxt = money(p.get("manualPrice")) if p.get("method") == "MANUAL" else (f"auto {p.get('markupPercent')}%" if p.get("method") else "—")
        L.append(f"| {e['sheet']} | {e['row']} | {e['sheetCode']} | {e['code'] or '—'} | {e['matchMethod']} | {money(e['totalCost'])} | {ptxt} | {e['status']} |")
    L += ["", "## Incidencias", "", "| Hoja | Fila | Código | Tipo | Motivo |", "|---|---:|---|---|---|"]
    for i in sorted(issues, key=lambda x: (x["sheet"], x["row"] or 0)):
        L.append(f"| {i['sheet']} | {i['row'] or ''} | {i['code'] or ''} | {i['severity']} | {i['reason']} |")
    (out / "reporte.md").write_text("\n".join(L) + "\n", encoding="utf-8")


# ------------------------------------------------------------------------------------------- SQL
def q(v):
    if v is None:
        return "null"
    if isinstance(v, (int, Decimal)):
        return str(v)
    return "'" + str(v).replace("'", "''") + "'"


def build_sql(plan, statuses):
    entries = [e for e in plan["entries"] if e["status"] in statuses and e["code"]]
    suppliers = sorted({ci["supplier"] for e in entries for ci in e["costItems"] if ci["supplier"]})
    fabrics = sorted({(m["material"], m["type"]) for e in entries for m in e["materials"]})
    ref = plan.get("referencePrices", {})
    codes = ", ".join(q(e["code"]) for e in entries)
    S = [f"-- Generado por scripts/excel_economics.py desde {plan['source']} ({len(entries)} productos).",
         "-- Revisar antes de ejecutar. Idempotente: puede ejecutarse más de una vez (clave: product_cost_items.source_reference).",
         "-- Ejecutar en una sola transacción:  psql \"$DATABASE_URL\" -v ON_ERROR_STOP=1 -f aplicar.sql", "",
         "begin;", "",
         "-- 0. Respaldo de lo que se va a modificar (tablas excel_bk_*, se pueden borrar después de validar)",
         "create table if not exists excel_bk_products as select now() as backed_up_at, p.* from products p where false;",
         "create table if not exists excel_bk_product_materials as select now() as backed_up_at, pm.* from product_materials pm where false;",
         "create table if not exists excel_bk_product_cost_items as select now() as backed_up_at, ci.* from product_cost_items ci where false;",
         f"insert into excel_bk_products select now(), p.* from products p where p.base_code in ({codes});",
         f"insert into excel_bk_product_materials select now(), pm.* from product_materials pm join products p on p.id = pm.product_id where p.base_code in ({codes});",
         f"insert into excel_bk_product_cost_items select now(), ci.* from product_cost_items ci join products p on p.id = ci.product_id where p.base_code in ({codes});", "",
         "-- 1. Proveedores (sólo nombre; nunca se fusionan ni se modifican los existentes)"]
    for s in suppliers:
        S.append(f"insert into suppliers (trade_name, notes) select {q(s)}, 'Registrado desde el archivo de precios; completar datos de contacto.' "
                 f"where not exists (select 1 from suppliers where lower(trim(trade_name)) = lower({q(s)}));")
    S += ["", "-- 2. Materiales de tela/piel de referencia (si ya existen, se respeta su precio vigente)"]
    for i, (name, typ) in enumerate(fabrics, 1):
        S.append(f"insert into materials (code, name, material_type_id, unit_code, unit_price, notes) "
                 f"select {q('XLS-TELA-' + str(i))}, {q(name)}, (select id from material_types where name = {q(typ)}), 'ML', {q(Decimal(ref.get(name, '0')))}, "
                 f"'Precio de referencia del archivo de precios (pendiente de confirmar).' where not exists (select 1 from materials where lower(name) = lower({q(name)}));")
    S += ["", "-- 3. Productos"]
    for e in entries:
        c = q(e["code"])
        p = e["price"]
        lg = e["logistics"]
        sets = [f"cost_method = {q(e['costMethod'])}", "cost_validation = 'FILE_PENDING_VALIDATION'", f"economic_source = {q(e['economicSource'][:500])}",
                f"packaging_cost = {lg['packaging']}", "packaging_mode = 'IN_COST'", f"freight_cost = {lg['freight']}", "freight_mode = 'IN_COST'",
                f"logistics_cost = {lg['combined']}", "logistics_mode = 'IN_COST'", "updated_at = now()", "version = version + 1"]
        if p["method"] == "MANUAL":
            sets += ["price_method = 'MANUAL'", f"manual_price = {p['manualPrice']}", "manual_price_source = 'FILE'",
                     f"markup_strategy = {q(e['suggestedMarkup']['markupStrategy'])}", f"markup_percent = {e['suggestedMarkup']['markupPercent']}"]
        else:
            sets += ["price_method = 'AUTOMATIC'", f"markup_strategy = {q(p['markupStrategy'])}", f"markup_percent = {p['markupPercent']}"]
        S += [f"-- {e['code']} · {e['economicSource']}", f"update products set {', '.join(sets)} where base_code = {c};"]
        # composición heredada de la carga anterior (proveedores y conceptos modelados como materiales): se sustituye por presupuestos
        S.append("delete from product_materials pm using products p, materials m where p.id = pm.product_id and m.id = pm.material_id and p.base_code = " + c +
                 " and (m.name like 'Mano de obra · %' or m.name in ('Costo de proveedor (sin desglose)', 'Insumos varios', 'Acero inoxidable', 'Acabado Bona', 'Patas', "
                 "'Herrajes', 'Mosaico', 'Mármol (Mármoles Verona)', 'Laca'));")
        for i, m in enumerate(e["materials"]):
            if m["mode"] == "AUTOMATIC":
                vals = f"{m['quantity']}, 'ML', 'LINEAR', {i}, 'PER_UNIT', null, 'AUTOMATIC'"
            else:
                vals = f"null, 'ML', 'LINEAR', {i}, 'PER_PRODUCT', {q(Decimal(m['amount'])) if m['amount'] else 'null'}, 'MANUAL'"
            S.append("insert into product_materials (product_id, material_id, quantity, unit_code, scaling, sort_order, cost_basis, product_cost, cost_mode) "
                     f"select p.id, (select id from materials where lower(name) = lower({q(m['material'])}) order by id limit 1), {vals} from products p where p.base_code = {c} "
                     "on conflict (product_id, material_id) do update set quantity = excluded.quantity, cost_basis = excluded.cost_basis, "
                     "product_cost = excluded.product_cost, cost_mode = excluded.cost_mode, updated_at = now();")
        for i, ci in enumerate(e["costItems"]):
            sup = f"(select id from suppliers where lower(trim(trade_name)) = lower({q(ci['supplier'])}) order by id limit 1)" if ci["supplier"] else "null"
            S.append("insert into product_cost_items (product_id, supplier_id, concept, cost_type, amount, quantity, scaling, validation_status, source_reference, notes, sort_order) "
                     f"select p.id, {sup}, {q(ci['concept'])}, {q(ci['costType'])}, {ci['amount'] if ci['amount'] is not None else 'null'}, {ci['quantity']}, {q(ci['scaling'])}, "
                     f"'FILE_PENDING_VALIDATION', {q(ci['sourceReference'][:500])}, {q((ci['notes'] or None) and ci['notes'][:500])}, {i} from products p where p.base_code = {c} "
                     "on conflict (product_id, source_reference) where source_reference is not null do update set supplier_id = excluded.supplier_id, concept = excluded.concept, "
                     "cost_type = excluded.cost_type, amount = excluded.amount, quantity = excluded.quantity, scaling = excluded.scaling, notes = excluded.notes, "
                     "sort_order = excluded.sort_order, updated_at = now() where product_cost_items.validation_status = 'FILE_PENDING_VALIDATION';")
    S += ["", "-- 4. Verificación: productos con materiales que no vienen del archivo (revisar: con método MIXED también se suman)",
          "select p.base_code, m.name, pm.cost_mode from product_materials pm join products p on p.id = pm.product_id join materials m on m.id = pm.material_id",
          f" where p.base_code in ({codes}) and m.name not in ({', '.join(q(n) for n, _ in fabrics) or q('')}) order by 1;", "",
          "-- 5. Verificación: materiales cuyo precio vigente difiere del precio de referencia del archivo (el costo calculado cambiará)",
          "select m.name, m.unit_price as precio_vigente, x.ref as precio_archivo from materials m join (values "
          + (", ".join(f"({q(n)}, {q(Decimal(ref[n]))})" for n, _ in fabrics if n in ref) or "('', 0)") + ") as x(name, ref) on lower(m.name) = lower(x.name) "
          "where m.unit_price <> x.ref;", "",
          "-- Revisar los resultados y entonces:  commit;   (o rollback; para descartar)", ""]
    return "\n".join(S)


# ------------------------------------------------------------------------------------------- CLI
def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    p1 = sub.add_parser("plan")
    p1.add_argument("xlsx")
    p1.add_argument("--out", required=True)
    p1.add_argument("--catalog", default=str(Path(__file__).resolve().parent.parent / "data" / "catalog"))
    p1.add_argument("--products")
    p2 = sub.add_parser("sql")
    p2.add_argument("plan")
    p2.add_argument("--out", required=True)
    p2.add_argument("--include", default="READY", help="Estados a incluir, separados por coma (por omisión sólo READY).")
    a = ap.parse_args()

    if a.cmd == "plan":
        src = Path(a.xlsx)
        out = Path(a.out)
        out.mkdir(parents=True, exist_ok=True)
        existing = None
        if a.products:
            existing = set()
            for f in a.products.split(","):
                d = json.load(open(f, encoding="utf-8"))
                for p in (d["content"] if isinstance(d, dict) else d):
                    existing.add(p["baseCode"])
        sheets = read_workbook(src)
        blocks, issues = extract(sheets, src.name)
        by_cat, refs_by = load_catalog(Path(a.catalog))
        entries, more, ref_price = build_plan(blocks, by_cat, refs_by, existing)
        issues += more
        plan = {"source": src.name, "entries": entries, "issues": issues, "referencePrices": ref_price}
        (out / "plan.json").write_text(json.dumps(plan, ensure_ascii=False, indent=1, default=str), encoding="utf-8")
        write_report(out, src.name, entries, issues, ref_price, existing)
        st = collections.Counter(e["status"] for e in entries)
        print(f"{len(entries)} bloques · {dict(st)} · incidencias {len(issues)} -> {out / 'plan.json'}, {out / 'reporte.md'}")
    else:
        plan = json.load(open(a.plan, encoding="utf-8"))
        sql = build_sql(plan, set(a.include.split(",")))
        Path(a.out).write_text(sql, encoding="utf-8")
        print(f"SQL escrito en {a.out} (no se ejecutó).")


if __name__ == "__main__":
    sys.exit(main())
