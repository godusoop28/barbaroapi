#!/usr/bin/env python3
"""
Genera PENDIENTES_CATALOGO_BARBARO.md a partir de data/catalog (cifras reales de la extracción).

Uso:  python -I scripts/pending-report.py data/catalog PENDIENTES_CATALOGO_BARBARO.md
"""
import json
import sys
from collections import defaultdict
from pathlib import Path


def main():
    d = Path(sys.argv[1] if len(sys.argv) > 1 else "data/catalog")
    out = Path(sys.argv[2] if len(sys.argv) > 2 else "PENDIENTES_CATALOGO_BARBARO.md")
    P = json.loads((d / "catalog-products.json").read_text(encoding="utf-8"))["products"]
    M = json.loads((d / "catalog-materials.json").read_text(encoding="utf-8"))["materials"]
    R = json.loads((d / "catalog-price-references.json").read_text(encoding="utf-8"))["references"]
    rep = json.loads((d / "catalog-extraction-report.json").read_text(encoding="utf-8"))
    L = []
    w = L.append

    def table(rows, head):
        w("| " + " | ".join(head) + " |")
        w("|" + "---|" * len(head))
        for r in rows:
            w("| " + " | ".join(str(x) if x not in (None, "") else "—" for x in r) + " |")
        w("")

    c = rep["counts"]
    w("# Pendientes del catálogo Barbaro")
    w("")
    w("Generado por `scripts/pending-report.py` a partir de la extracción del documento **CATÁLOGO BARBARO CON PRECIOS.pdf** "
      f"({c['pages']} páginas). Nada de lo listado se corrigió en silencio: cada punto conserva su página de origen y requiere confirmación de Barbaro.")
    w("")
    w("## Resumen de la extracción")
    w("")
    table([
        ("Páginas analizadas", c["pages"]), ("Páginas de producto", c["product_pages"]), ("Páginas de muestras de materiales", c["material_sample_pages"]),
        ("Productos/presentaciones extraídos", c["products"]), ("Primera tanda (preparada para carga)", c["products_first_batch"]),
        ("Siguiente tanda (preparada, no incluida en la primera carga)", c["products_next_batch"]),
        ("Referencias de precio publicadas", c["price_references"]), ("Precios ambiguos (pendientes de confirmación)", c["price_references_pending_confirmation"]),
        ("Presentaciones sin precio publicado", c["products_without_price"]), ("Presentaciones sin medidas", c["products_without_dimensions"]),
        ("Materiales", c["materials"]), ("Materiales con fotografía verificada", c["materials_with_verified_image"]),
        ("Fotografías de producto (una por ficha)", c["product_images"]),
        ("Categorías sin productos en el PDF", ", ".join(c["categories_without_products"])),
    ], ["Concepto", "Cantidad"])

    w("## Estado de la carga")
    w("")
    w("- **Render PostgreSQL:** primera tanda CARGADA el 3 de diciembre de 2026, con autorización de Barbaro y respaldo previo (`pg_dump`): "
      "98 productos, 93 materiales, 106 referencias de precio, 62 materiales mencionados y 1 condición comercial nueva («Cuidados»). "
      "La siguiente tanda (138 presentaciones) NO se ha cargado.")
    w("- **Fotografías:** por indicación de Barbaro, la carga se hizo SIN fotografías. No se ha subido ninguna imagen a Cloudinary; "
      "las fotografías existen sólo localmente en `data/catalog/images/`.")
    w("- **Condiciones comerciales:** «Anticipo y liquidación», «Garantía» y «Fabricación y tiempo de entrega» ya tenían texto en producción y se conservaron; "
      "«Condiciones de entrega» (marcador provisional) se reemplazó por el texto del catálogo.")
    w("- **Todos los productos** quedan *pendientes de configuración de costos*: el catálogo no contiene costos, consumos, márgenes ni proveedores.")
    w("")

    by_code = {p["code"]: p for p in P}
    nop = [p for p in P if "Pendiente de confirmar precio de catálogo" in p["pending"] and not any(r["product_code"] == p["code"] for r in R)]
    w(f"## Productos sin precio publicado ({len(nop)})")
    w("")
    table([(p["code"], p["original_catalog_code"], p["presentation_label"], p["page"], "1" if p["batch"] == 1 else "2") for p in nop],
          ["Código", "Código original", "Presentación", "Página", "Tanda"])

    nod = [p for p in P if "Pendiente de confirmar medidas" in p["pending"]]
    w(f"## Productos sin medidas ({len(nod)})")
    w("")
    table([(p["code"], p["original_catalog_code"], p["presentation_label"], p["page"]) for p in nod], ["Código", "Código original", "Presentación", "Página"])

    amb = [r for r in R if r["verification_status"] == "PENDING_CONFIRMATION"]
    w(f"## Precios ambiguos ({len(amb)})")
    w("")
    table([(r["product_code"], r["original_text"], r["source_page"], r["source_notes"]) for r in amb], ["Código", "Texto original", "Página", "Observación"])

    w("## Códigos repetidos en el catálogo")
    w("")
    if rep["repeated_codes"]:
        for x in rep["repeated_codes"]:
            w(f"- «{x['code']}» aparece en las páginas {', '.join(map(str, x['pages']))}. {x['resolution']}")
    else:
        w("- Ninguno.")
    w("")

    w("## Materiales sin unidad confirmada y sin costo")
    w("")
    w(f"Los {len(M)} materiales se registran con **precio pendiente** (nunca $0) y **unidad propuesta pendiente de confirmar**.")
    w("")
    groups = defaultdict(list)
    for m in M:
        groups[m["type"]].append(m)
    table([(t, len(ms), ms[0]["unit_code"], ", ".join(m["name"] for m in ms)) for t, ms in groups.items()], ["Tipo", "Cantidad", "Unidad propuesta", "Materiales"])
    no_img = [m["name"] for m in M if not m["image"]]
    w(f"Materiales sin fotografía de muestra ({len(no_img)}): {', '.join(no_img)}. Se registran porque las fichas los mencionan expresamente; su muestra queda pendiente.")
    w("")
    w("Clasificaciones por validar:")
    w("")
    w("- **Telas de exterior Sunbrella (p. 169):** se propusieron dentro de *Tela premium* porque no existe un tipo independiente de tela de exterior. Barbaro debe confirmar su clasificación y rango.")
    w("- **Piel sintética (p. 165):** clasificada en el tipo *Piel* con el prefijo «Piel sintética — ». No es piel genuina y no debe recibir el costo de piel natural.")
    w("- **Acero — acabado negro / acabado café oxidado o rústico:** confirmar si son materiales distintos o acabados comerciales del acero. El catálogo usa tanto «café oxidado» como «café rústico».")
    w("- **Teca:** el catálogo usa la grafía «TEKA (MADERA EXTERIOR)» en la muestra (p. 171) y «TECA» en las fichas. Se normalizó como «Teca».")
    w("- **Maderas genéricas vs. acabados:** «Nogal» y «Encino» (genéricos, mencionados en fichas) se registran aparte de los acabados *Nogal aceite/ultramate* y *Encino medio/negro/chocolate/claro*.")
    w("- **Rattan sintético y Bejuco** (tipo Tejido) se registraron porque aparecen en fichas (p. 71, 72, 82).")
    w("")

    alt = [p for p in P if any(m["alternative_group"] == "MADERA" for m in p["materials_identified"])]
    w(f"## Productos con alternativas de fabricación no resueltas ({len(alt)})")
    w("")
    w("Las maderas alternativas NO se suman: se elige una por fabricación. Ningún producto tiene composición de materiales cargada.")
    w("")
    table([(p["code"], p["page"], ", ".join(m["material"] for m in p["materials_identified"] if m["alternative_group"] == "MADERA")) for p in alt],
          ["Código", "Página", "Maderas alternativas"])
    w("- **Sofá 003 (p. 4):** la diferencia publicada de $3,000 entre «Nogal + tela» y «Encino o rosa morada + tela» NO se convirtió en una regla general del nogal. Confirmar si es exclusiva del producto o una regla reutilizable.")
    w("- **Sofá modular 012 (p. 14):** publica precios «Nogal + tela» y «Encino + tela» por módulo (siguiente tanda).")
    w("")

    mods = [p for p in P if p.get("image_note") and "módulo" in p["image_note"]]
    w(f"## Fotografías de módulos que corresponden a conjuntos completos ({len(mods)})")
    w("")
    w("No existen fotografías individuales de cada módulo. Se reutiliza la fotografía del conjunto como referencia visual del modelo; no se generaron imágenes ficticias.")
    w("")
    table([(p["code"], p["page"], p["image"]) for p in mods], ["Código", "Página", "Fotografía del conjunto"])

    axes = [p for p in P if p["dimensions"]["length"] is not None and not p["dimensions"]["axes_confirmed"]]
    w(f"## Medidas con ejes por confirmar ({len(axes)})")
    w("")
    w("Las fichas enmarcadas publican pares «A × B» sin indicar ejes. Se propuso largo × ancho y se conserva el texto original. "
      "Afecta, entre otros, a: " + ", ".join(p["code"] for p in axes[:40]) + ("…" if len(axes) > 40 else "") + ".")
    w("")

    w("## Diferencias entre condiciones comerciales")
    w("")
    w("- El sistema traía condiciones provisionales (migración V7) con «6 a 8 semanas»; el catálogo (p. 1 y 174) indica **8 a 10 semanas** a partir de la confirmación del anticipo. La carga reemplaza los textos provisionales sólo si nadie los editó; si fueron editados, conserva el texto del usuario y lo reporta como conflicto.")
    w("- El catálogo escribe «BÁRBARO INTERIORISMO» (con acento) en la página 174; el sistema usa **Barbaro Interiorismo** sin acento por instrucción de la clienta.")
    w("- Condiciones provisionales sin texto oficial en el catálogo: «Naturaleza de la madera» y «Cambios en dimensiones y acabados» siguen marcadas como pendientes de validar.")
    w("- No se recibió el documento **Especificaciones.pdf** en esta sesión: no se contrastaron sus condiciones con las del catálogo. Pendiente de revisar.")
    w("- La entrega gratuita aplica sólo en la Zona Metropolitana de Guadalajara hasta primer nivel: el flete NO se configuró en cero para todos los productos.")
    w("")

    w("## Reglas de precio todavía no proporcionadas")
    w("")
    w("- Costo extra de **tapicería Revolution** (p. 166), **tapicería premium** (p. 167) y **piel premium** (p. 168): el catálogo indica un costo adicional sin importe ni porcentaje.")
    w("- Diferencia entre **piel sintética / tela base** y **piel genuina** (Sofá 007, 008 y módulos): se conservan como referencias, no como regla.")
    w("- Diferencia por **madera** (Sofá 003, Sofá modular 012).")
    w("- **Piedra** en mesas de centro 002 y 003: «cotización varía dependiendo de la piedra».")
    w("- Costos unitarios de todos los materiales, consumos por producto, carpintería, tapicería, flete, embalaje y margen comercial.")
    w("")

    w("## Otras observaciones del documento")
    w("")
    seen = set()
    for p in P:
        for f in p["flags"]:
            if f.startswith("Posible error") or "rectangular" in f or "mismo largo" in f or "sin unidad" in f or "set de varias" in f:
                k = (p["original_catalog_code"], f)
                if k not in seen:
                    seen.add(k)
                    w(f"- p. {p['page']} · {p['original_catalog_code']}: {f}")
    for n in rep["notes"]:
        w(f"- {n}")
    mce = [r for r in R if r["product_code"].startswith("MCE-006")]
    if len(mce) == 2:
        w(f"- p. 116 · MESA DE CENTRO 006: la presentación 1.50 × 0.40 m publica ${mce[1]['reference_price_mxn']:,} y la de 1.50 × 0.90 m ${mce[0]['reference_price_mxn']:,} (la más pequeña es más cara). Verificar.")
    w("- Categorías **Cuadros** y **Barbaritos**: el PDF no incluye productos; se conservan vacías.")
    w("")
    w("## Cómo continuar")
    w("")
    w("1. Confirmar con Barbaro los puntos anteriores (precios ambiguos, medidas, clasificaciones y reglas).")
    w("2. Capturar en el sistema el precio unitario y la unidad de cada material (Catálogo → Materiales).")
    w("3. En cada producto: Editar → seleccionar los materiales de fabricación y sus cantidades (la pestaña «Catálogo» muestra las referencias publicadas y los materiales mencionados).")
    w("4. Definir la estrategia de ganancia (Configuración) y las reglas de precio por material.")
    w("5. Cargar la siguiente tanda: `scripts/seed-catalog.sh simulate all` y, con autorización, `load all --images`.")
    out.write_text("\n".join(L) + "\n", encoding="utf-8")
    print(f"Escrito {out} ({len(L)} líneas)")


if __name__ == "__main__":
    main()
