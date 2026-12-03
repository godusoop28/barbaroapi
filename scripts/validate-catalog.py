#!/usr/bin/env python3
"""
Validación de los archivos de data/catalog antes de cargarlos.

Uso:  python -I scripts/validate-catalog.py data/catalog
Sale con código 1 si encuentra errores. No modifica nada.

Comprueba:
  * Las 16 categorías y los 10 tipos de material.
  * Códigos de producto únicos y categoría válida.
  * Que las tablas revisadas de la primera tanda (sofás, módulos, sillones, bancas) coinciden
    exactamente con lo extraído del PDF: medidas, precios y página.
  * Que los precios publicados son referencias (nunca costos): ningún producto trae costo,
    cantidades, proveedor ni margen.
  * Que el precio ambiguo del Sofá 007 (2 plazas, piel sintética) quedó pendiente sin corregirse.
  * Que cada imagen referenciada existe y que las muestras sin verificar no tienen imagen.
  * Materiales únicos por tipo; Buttermilk y Chocolate no se registran como tela premium.
"""
import json
import sys
from pathlib import Path

CATEGORIES = {"SOF", "SAC", "BAN", "TAB", "SIL", "BCO", "ESP", "PED", "MCE", "MLA", "COM", "CRE", "CAM", "ESC", "CUA", "BAR"}
MATERIAL_TYPES = {"Madera", "Tela estándar", "Tela premium", "Piel", "Tapicería", "Carpintería", "Herrería", "Tejido", "Piedra", "Cristales"}

# código: (largo, ancho, {condición: precio}, página)   condición None = precio único
EXPECTED = {
    "SOF-001-2P": (2.50, 1.00, {None: 29300}, 2), "SOF-001-3P": (3.00, 1.00, {None: 34200}, 2),
    "SOF-002-2P": (2.30, 1.06, {None: 29800}, 3), "SOF-002-3P": (2.80, 1.06, {None: 38400}, 3),
    "SOF-003-2P": (2.20, 1.00, {"NOGAL + TELA": 41800, "ENCINO Y RM + TELA": 38800}, 4),
    "SOF-003-3P": (3.00, 1.00, {"NOGAL + TELA": 54200, "ENCINO Y RM + TELA": 51200}, 4),
    "SOF-004-2P": (2.20, 1.06, {None: 32900}, 5), "SOF-004-3P-250": (2.50, 1.06, {None: 37500}, 5),
    "SOF-004-3P-300": (3.00, 1.06, {None: 42600}, 5), "SOF-005-2P": (2.50, 0.94, {None: 39500}, 6),
    "SOF-005-3P": (3.00, 0.94, {None: 45000}, 6), "SOF-006": (3.05, 1.00, {None: 45000}, 7),
    "SOF-007-2P": (1.33, 1.04, {"PIEL SINTÉTICA": None, "PIEL GENUINA": 48000}, 8),
    "SOF-007-3P": (1.74, 1.04, {"PIEL SINTÉTICA": 43000, "PIEL GENUINA": 53000}, 8),
    "SOF-MOD-007-ESQ": (1.04, 1.04, {}, 9),
    "SOF-MOD-007-CEN": (0.85, 1.04, {"PIEL SINTÉTICA": 25000, "PIEL GENUINA": 30800}, 9),
    "SOF-MOD-007-OTT": (0.85, 0.87, {"PIEL SINTÉTICA": 15000, "PIEL GENUINA": 21000}, 9),
    "SOF-008-2P": (2.20, 1.07, {"PIEL SINTÉTICA/ TELA BASE": 32000, "PIEL GENUINA": 37000}, 10),
    "SOF-008-3P": (3.00, 1.07, {"PIEL SINTÉTICA/ TELA BASE": 38000, "PIEL GENUINA": 43000}, 10),
    "SOF-009-2P": (2.20, 1.00, {None: 33300}, 11), "SOF-009-3P-250": (2.50, 1.00, {None: 37800}, 11),
    "SOF-009-3P-300": (3.00, 1.00, {None: 42300}, 11), "SOF-010-2P": (2.20, 1.00, {None: 33000}, 12),
    "SOF-010-3P": (3.10, 1.00, {None: 42300}, 12), "SOF-EXT-001-2P": (2.20, 1.00, {None: 56900}, 22),
    "SOF-EXT-001-3P": (3.00, 1.00, {None: 69900}, 22),
    "SOF-MOD-014-ESQ": (1.25, 1.15, {None: 17500}, 16), "SOF-MOD-014-CEN": (0.90, 1.15, {None: 15000}, 16),
    "SOF-MOD-014-OTT": (0.90, 0.85, {None: 11600}, 16), "SOF-MOD-015-ESQ": (0.90, 0.90, {None: 16800}, 17),
    "SOF-MOD-015-CEN": (0.90, 0.90, {None: 15800}, 17), "SOF-MOD-015-OTT": (0.90, 0.90, {None: 13500}, 17),
    "SOF-MOD-016-ESQ": (1.10, 1.05, {None: 15000}, 18), "SOF-MOD-016-CEN": (0.80, 1.05, {None: 12000}, 18),
    "SOF-MOD-016-OTT": (1.10, 1.05, {None: 10800}, 18), "SOF-MOD-017-ESQ": (1.05, 1.05, {None: 15600}, 19),
    "SOF-MOD-017-CEN": (0.80, 1.05, {None: 12700}, 19), "SOF-MOD-017-OTT": (0.80, 0.80, {None: 9000}, 19),
    "SOF-MOD-018-ESQ": (1.20, 1.20, {None: 16000}, 20), "SOF-MOD-018-CEN": (0.90, 1.20, {None: 14000}, 20),
    "SOF-MOD-018-OTT": (1.20, 1.20, {None: 11000}, 20), "SOF-MOD-019-ESQ": (1.05, 1.05, {None: 18000}, 21),
    "SOF-MOD-019-CEN": (0.85, 1.05, {None: 16000}, 21), "SOF-MOD-019-OTT": (1.05, 1.05, {None: 13000}, 21),
    "SAC-001-TEL": (0.60, 0.63, {"TELA": 12000}, 23), "SAC-001-PIE": (0.60, 0.63, {"PIEL": 16000}, 24),
    "SAC-002": (0.70, 0.84, {None: 15000}, 25), "SAC-003-TEL": (0.90, 0.80, {"TELA": 16000}, 26),
    "SAC-003-PIE": (0.90, 0.80, {"PIEL": 18000}, 27), "SAC-004": (0.70, 0.65, {None: 14000}, 28),
    "SAC-005": (0.80, 0.80, {None: 14000}, 29), "SAC-006": (0.75, 0.75, {None: 16000}, 30),
    "SAC-007": (0.70, 0.70, {None: 15500}, 31), "SAC-008": (0.80, 0.80, {None: 14000}, 32),
    "SAC-009": (0.85, 0.80, {None: 17000}, 33), "SAC-010": (0.75, 0.85, {"TELA": 22800, "PIEL": 25600}, 34),
    "SAC-011": (1.06, 1.00, {None: 16000}, 35), "SAC-012": (0.85, 1.04, {"TELA": 25000, "PIEL": 29800}, 36),
    "SAC-013": (1.00, 1.07, {None: 18500}, 37), "SAC-014": (0.82, 0.57, {None: 16200}, 38),
    "SAC-015": (0.75, 0.75, {"PIEL": 22500}, 39), "SAC-016": (0.83, 0.86, {None: 13200}, 40),
    "SAC-017": (0.91, 1.50, {None: 19500}, 41), "SAC-018": (None, None, {}, 42),
    "SAC-EXT-001": (0.80, 0.60, {None: 14000}, 43), "SAC-EXT-002": (0.70, 0.65, {None: 12500}, 44),
    "SAC-EXT-003": (0.86, 0.83, {None: 20600}, 45),
    "BAN-001-180": (1.80, 0.50, {None: 29600}, 47), "BAN-001-140": (1.40, 0.50, {None: 24200}, 47),
    "BAN-002-180": (1.80, 0.70, {"PIEL": 26300}, 48), "BAN-002-140": (1.40, 0.70, {"PIEL": 21400}, 48),
    "BAN-003-180": (1.80, 0.60, {"PIEL": 24300}, 49), "BAN-003-140": (1.40, 0.60, {"PIEL": 18900}, 49),
    "BAN-004-180": (1.80, 0.80, {"PIEL": 28600}, 50),
}
EXPECTED_MATERIALS = {
    "SOF-003-2P": {"Nogal", "Encino", "Rosa morada"}, "SOF-EXT-001-2P": {"Teca"}, "SAC-001-TEL": {"Encino"},
    "SAC-002": {"Rosa morada"}, "SAC-003-TEL": {"Acero"}, "SAC-007": {"Rosa morada"}, "SAC-014": {"Roble"},
    "SAC-015": {"Acero inoxidable"}, "SAC-EXT-001": {"Acero"}, "SAC-EXT-002": {"Acero"},
    "SAC-EXT-003": {"Teca", "Tejido sintético"}, "BAN-001-180": {"Rosa morada"}, "BAN-002-180": {"Nogal"},
    "BAN-003-180": {"Acero"}, "BAN-004-180": {"Encino"},
}
FORBIDDEN_PRODUCT_KEYS = {"cost", "base_cost", "unit_cost", "fixed_price", "supplier", "supplier_id", "markup", "margin", "quantity"}


def main():
    d = Path(sys.argv[1] if len(sys.argv) > 1 else "data/catalog")
    sys.stdout.reconfigure(encoding="utf-8")
    P = json.loads((d / "catalog-products.json").read_text(encoding="utf-8"))
    M = json.loads((d / "catalog-materials.json").read_text(encoding="utf-8"))["materials"]
    R = json.loads((d / "catalog-price-references.json").read_text(encoding="utf-8"))["references"]
    errors, ok = [], 0

    def check(cond, msg):
        nonlocal ok
        if cond:
            ok += 1
        else:
            errors.append(msg)

    products = P["products"]
    check(set(P["categories"]) == CATEGORIES and len(P["categories"]) == 16, "Las categorías no son exactamente las 16 acordadas.")
    check({m["type"] for m in M} <= MATERIAL_TYPES, "Hay materiales con tipos fuera de los 10 acordados.")
    codes = [p["code"] for p in products]
    dup = sorted({c for c in codes if codes.count(c) > 1})
    check(not dup, f"Códigos duplicados: {dup}")
    by_code = {p["code"]: p for p in products}
    for p in products:
        check(p["category_code"] in CATEGORIES, f"{p['code']}: categoría inválida")
        check(not (FORBIDDEN_PRODUCT_KEYS & set(p)), f"{p['code']}: trae datos de costo/proveedor/cantidad inventados")
        check((d / "images" / p["image"]).is_file(), f"{p['code']}: falta la imagen {p['image']}")
        check(p["dimensions"]["unit"] == "m", f"{p['code']}: unidad de medida distinta de metros")
        cd = p.get("custom_dimensions")
        if cd and cd.get("enabled"):
            dim = {"LENGTH": "length", "DIAMETER": "diameter"}[cd["reference_dimension"]]
            check(p["dimensions"].get(dim), f"{p['code']}: medidas personalizadas sin medida original de referencia")

    refs = {}
    for r in R:
        refs.setdefault(r["product_code"], []).append(r)
        check(r["product_code"] in by_code, f"Referencia de precio sin producto: {r['product_code']}")
        check(r["tax_included"] is False, f"{r['product_code']}: los precios del catálogo no incluyen IVA")
        check(r["verification_status"] in ("EXTRACTED", "PENDING_CONFIRMATION"), f"{r['product_code']}: estado inválido")
        check((r["reference_price_mxn"] is None) == (r["verification_status"] == "PENDING_CONFIRMATION"),
              f"{r['product_code']}: precio pendiente sin estado PENDING_CONFIRMATION (o viceversa)")

    for code, (ln, wd, prices, page) in EXPECTED.items():
        p = by_code.get(code)
        check(p is not None, f"No se extrajo {code}")
        if not p:
            continue
        check(p["batch"] == 1, f"{code} debería estar en la primera tanda")
        check(p["page"] == page, f"{code}: página {p['page']} ≠ {page}")
        check(p["dimensions"]["length"] == ln and p["dimensions"]["width"] == wd,
              f"{code}: medidas {p['dimensions']['length']}×{p['dimensions']['width']} ≠ {ln}×{wd}")
        got = {r["material_condition"]: r["reference_price_mxn"] for r in refs.get(code, [])}
        check(got == prices, f"{code}: precios {got} ≠ {prices}")
    for code, mats in EXPECTED_MATERIALS.items():
        got = {m["material"] for m in by_code[code]["materials_identified"]}
        check(mats <= got, f"{code}: faltan materiales identificados {mats - got}")

    s7 = [r for r in refs.get("SOF-007-2P", []) if r["material_condition"] == "PIEL SINTÉTICA"]
    check(len(s7) == 1 and s7[0]["reference_price_mxn"] is None and "$37,00" in s7[0]["original_text"],
          "SOF-007-2P piel sintética debe conservar «$37,00» como pendiente sin corregir")
    alt = [m for m in by_code["SOF-003-2P"]["materials_identified"] if m["material"] in ("Nogal", "Encino", "Rosa morada")]
    check(all(m["alternative_group"] == "MADERA" for m in alt), "SOF-003: las maderas deben registrarse como alternativas")

    names = [(m["type"], m["name"].lower()) for m in M]
    check(len(names) == len(set(names)), "Materiales duplicados por tipo y nombre")
    premium = {m["name"] for m in M if m["type"] == "Tela premium"}
    check("Buttermilk" not in premium and "Chocolate" not in premium, "Buttermilk/Chocolate no deben ser tela premium")
    for m in M:
        if m["image"]:
            check(m["image_verified"] and (d / "images" / m["image"]).is_file(), f"Material {m['name']}: imagen no verificada o inexistente")
    counts = {"Tela estándar": 20, "Tela premium": 8 + 15 + 8}
    for t, n in counts.items():
        check(sum(1 for m in M if m["type"] == t) == n, f"Se esperaban {n} materiales de tipo {t}")
    check(sum(1 for m in M if m["name"].startswith("Piel sintética — ")) == 9, "Se esperaban 9 pieles sintéticas")

    print(f"Comprobaciones correctas: {ok}")
    print(f"Productos: {len(products)} (primera tanda {sum(1 for p in products if p['batch'] == 1)}), "
          f"referencias de precio: {len(R)}, materiales: {len(M)}")
    if errors:
        print(f"ERRORES ({len(errors)}):")
        for e in errors:
            print("  -", e)
        sys.exit(1)
    print("Validación sin errores.")


if __name__ == "__main__":
    main()
