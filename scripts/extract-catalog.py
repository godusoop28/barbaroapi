#!/usr/bin/env python3
"""
Extracción del «CATÁLOGO BARBARO CON PRECIOS.pdf» (175 páginas) a archivos estructurados.

Uso (Python 3.10+, PyMuPDF y Pillow):
    python -I scripts/extract-catalog.py "<ruta al PDF>" data/catalog

Genera (de forma determinista; volver a ejecutarlo produce los mismos archivos):
    data/catalog/catalog-products.json          productos/presentaciones con medidas, materiales y página
    data/catalog/catalog-materials.json         materiales reales (páginas 164-172 y fichas)
    data/catalog/catalog-price-references.json  precios publicados = REFERENCIAS (nunca costos)
    data/catalog/catalog-extraction-report.json clasificación de páginas, advertencias y conteos
    data/catalog/images/products/*.jpg          fotografías reales recortadas del catálogo
    data/catalog/images/materials/*.jpg         muestras reales recortadas del catálogo

Reglas que sigue el script:
  * Lee el texto nativo del PDF con sus coordenadas. Cada precio se asocia a su presentación por
    posición (misma fila y, si no, la presentación más cercana encima en la misma columna).
  * Un importe con formato irregular (ej. "$37,00") NO se corrige: se conserva el texto original
    y se marca PENDING_CONFIRMATION sin importe numérico.
  * No inventa medidas, precios, cantidades, costos ni proveedores.
  * Las fotografías se obtienen renderizando la página y recortando únicamente la región de la
    fotografía (sin encabezados, textos ni precios). Las proporciones y colores no se alteran.
  * Las muestras de materiales se recortan por celda; el nombre de cada celda se verificó
    visualmente y además se contrasta con el texto que el PDF tiene dentro de la celda.
"""
from __future__ import annotations

import io
import json
import re
import sys
import unicodedata
from pathlib import Path

import pymupdf
from PIL import Image

SOURCE_DOCUMENT = "CATÁLOGO BARBARO CON PRECIOS.pdf"
PRODUCT_ZOOM = 2.0      # 144 dpi: suficiente para pantalla y PDF de cotización
SWATCH_ZOOM = 3.0
JPEG_QUALITY = 82
MAX_SIDE = 1600

# ---------------------------------------------------------------------------------------------
# Utilidades de texto
# ---------------------------------------------------------------------------------------------

def norm(s: str) -> str:
    s = unicodedata.normalize("NFC", s).replace(" ", " ")
    return re.sub(r"\s+", " ", s).strip()


def fold(s: str) -> str:
    """Mayúsculas sin acentos para comparar."""
    s = unicodedata.normalize("NFD", norm(s).upper())
    return "".join(c for c in s if unicodedata.category(c) != "Mn")


def slug(s: str) -> str:
    return re.sub(r"[^a-z0-9]+", "-", fold(s).lower()).strip("-")


def num(s: str) -> float:
    return round(float(s), 2)


# ---------------------------------------------------------------------------------------------
# Títulos de fichas → categoría y prefijo de código
# ---------------------------------------------------------------------------------------------
# (patrón del título sin acentos, categoría, prefijo del código)
TITLE_RULES = [
    (r"SOFA MODULAR", "SOF", "SOF-MOD"),
    (r"SOFA EXTERIOR", "SOF", "SOF-EXT"),
    (r"SOFA", "SOF", "SOF"),
    (r"SILLON DE ACENTO EXTERIOR", "SAC", "SAC-EXT"),
    (r"SILLON DE ACENTO", "SAC", "SAC"),
    (r"BANCA CANTERA EXTERIOR", "BAN", "BAN-EXT"),
    (r"BANCA EXTERIOR", "BAN", "BAN-EXT"),
    (r"BANCA", "BAN", "BAN"),
    (r"TABURETE", "TAB", "TAB"),
    (r"SILLA TEJIDA EXTERIOR", "SIL", "SIL-EXT"),
    (r"SILLA EXTERIOR", "SIL", "SIL-EXT"),
    (r"SILLA", "SIL", "SIL"),
    (r"BANCO", "BCO", "BCO"),
    (r"ESPEJO", "ESP", "ESP"),
    (r"PEDESTAL", "PED", "PED"),
    (r"TOTEM", "PED", "PED-TOT"),
    (r"MESA DE CENTRO", "MCE", "MCE"),
    (r"MESA LATERAL", "MLA", "MLA"),
    (r"MESA COMEDOR EXTERIOR", "COM", "COM-EXT"),
    (r"MESA COMEDOR", "COM", "COM"),
    (r"CREDENZA", "CRE", "CRE"),
    (r"ESCITORIO", "ESC", "ESC"),      # grafía del catálogo (se reporta como posible error)
    (r"ESCRITORIO", "ESC", "ESC"),
    (r"CABECERA", "CAM", "CAM-CAB"),
    (r"CAMA", "CAM", "CAM"),
]
TITLE_RE = re.compile(r"^(" + "|".join(r[0] for r in TITLE_RULES) + r")\s+(\d{3})\b\s*(.*)$")

CATEGORIES = {
    "SOF": "Sofás", "SAC": "Sillones de acento", "BAN": "Bancas", "TAB": "Taburetes", "SIL": "Sillas",
    "BCO": "Bancos", "ESP": "Espejos", "PED": "Pedestales y tótems", "MCE": "Mesas de centro",
    "MLA": "Mesas laterales", "COM": "Comedores", "CRE": "Credenzas", "CAM": "Camas",
    "ESC": "Escritorios", "CUA": "Cuadros", "BAR": "Barbaritos",
}

# Primera tanda operativa. Las tablas de sofás, módulos, sillones y bancas son las revisadas por
# Barbaro; del resto de categorías se eligen algunos productos con medidas y precio claros y una
# sola condición comercial. Todo lo demás queda preparado como siguiente tanda.
FIRST_BATCH = {
    # Sofás
    "SOF-001-2P", "SOF-001-3P", "SOF-002-2P", "SOF-002-3P", "SOF-003-2P", "SOF-003-3P",
    "SOF-004-2P", "SOF-004-3P-250", "SOF-004-3P-300", "SOF-005-2P", "SOF-005-3P", "SOF-006",
    "SOF-007-2P", "SOF-007-3P", "SOF-MOD-007-ESQ", "SOF-MOD-007-CEN", "SOF-MOD-007-OTT",
    "SOF-008-2P", "SOF-008-3P", "SOF-009-2P", "SOF-009-3P-250", "SOF-009-3P-300",
    "SOF-010-2P", "SOF-010-3P", "SOF-EXT-001-2P", "SOF-EXT-001-3P",
    # Sofás modulares
    *[f"SOF-MOD-{n:03d}-{m}" for n in range(14, 20) for m in ("ESQ", "CEN", "OTT")],
    # Sillones de acento
    "SAC-001-TEL", "SAC-001-PIE", "SAC-002", "SAC-003-TEL", "SAC-003-PIE", "SAC-004", "SAC-005",
    "SAC-006", "SAC-007", "SAC-008", "SAC-009", "SAC-010", "SAC-011", "SAC-012", "SAC-013",
    "SAC-014", "SAC-015", "SAC-016", "SAC-017", "SAC-018", "SAC-EXT-001", "SAC-EXT-002", "SAC-EXT-003",
    # Bancas
    "BAN-001-180", "BAN-001-140", "BAN-002-180", "BAN-002-140", "BAN-003-180", "BAN-003-140", "BAN-004-180",
    # Selección verificada del resto de categorías
    "TAB-001", "TAB-002", "TAB-003",
    "SIL-001", "SIL-002", "SIL-003",
    "BCO-001", "BCO-002", "BCO-004",
    "ESP-001", "ESP-002", "ESP-003",
    "PED-002", "PED-003", "PED-004",
    "MCE-001", "MCE-004", "MCE-007",
    "MLA-001", "MLA-007", "MLA-008",
    "COM-001", "COM-002", "COM-003",
}

# Productos cuya dimensión de referencia para medidas personalizadas se propone.
CUSTOM_REFERENCE = {"SOF": "LENGTH", "BAN": "LENGTH"}
CUSTOM_EXCLUDED_PREFIXES = ("SOF-MOD-",)  # módulos: se cotizan por pieza

GENERAL_MANUFACTURING = {"value": 8, "max": 10, "unit": "WEEKS", "source_pages": [1, 174],
                         "note": "Plazo general del catálogo: fabricación sobre pedido 8 a 10 semanas a partir de la confirmación del anticipo."}

# ---------------------------------------------------------------------------------------------
# Materiales del catálogo
# ---------------------------------------------------------------------------------------------
# Celdas de muestras en coordenadas de página (pt). Cada nombre se verificó visualmente contra la
# etiqueta impresa sobre la muestra; el script además compara con el texto del PDF en la celda.

def _grid(xs, ys):
    return [(x0, y0, x1, y1) for (y0, y1) in ys for (x0, x1) in xs]

_px = lambda v: v * 1.2  # las celdas se midieron sobre un render a 60 dpi (810 pt = 675 px)
_cols5 = [(_px(a), _px(b)) for a, b in [(37, 150), (159, 272), (281, 394), (403, 516), (525, 638)]]
_cols3 = [(_px(a), _px(b)) for a, b in [(101, 244), (267, 409), (431, 574)]]
_cols4 = [(_px(a), _px(b)) for a, b in [(36, 178), (189, 332), (343, 485), (496, 638)]]

SWATCH_PAGES = [
    # página, tipo, prefijo de nombre, unidad propuesta, celdas, [(etiqueta impresa, nombre comercial)]
    (164, "Tela estándar", "", "ML",
     _grid(_cols5, [(_px(85), _px(228)), (_px(260), _px(403)), (_px(435), _px(578)), (_px(616), _px(758))]),
     [("DOVE", "Dove"), ("PARCHMENT", "Parchment"), ("BUTTERMILK", "Buttermilk"), ("CURRY", "Curry"), ("CHOCOLATE", "Chocolate"),
      ("MOSS", "Moss"), ("SIENA LINEN", "Siena Linen"), ("SIENA IVORY", "Siena Ivory"), ("CORBETT CORAL", "Corbett Coral"), ("CORBETT DUNE", "Corbett Dune"),
      ("OXFORD CAMEL", "Oxford Camel"), ("BELOVED/ ARMY GREEN", "Beloved Army Green"), ("BELOVED/ WOOD", "Beloved Wood"), ("BELOVED/ BEIGE", "Beloved Beige"), ("BELOVED/ FLAX", "Beloved Flax"),
      ("BELOVED/ BLACK", "Beloved Black"), ("TALISKER/ CLAY", "Talisker Clay"), ("VIVACITY SHADOW", "Vivacity Shadow"), ("TALISKER/ TAUPE", "Talisker Taupe"), ("TALISKER/ STEEL (BLUE)", "Talisker Steel Blue")]),
    (165, "Piel", "Piel sintética — ", "M2",
     _grid(_cols3, [(_px(121), _px(300)), (_px(321), _px(500)), (_px(521), _px(700))]),
     [("BURNT CAMEL", "Burnt Camel"), ("DAPPLE", "Dapple"), ("CARAMEL", "Caramel"),
      ("TRUFFLE", "Truffle"), ("GROUND COFFE", "Ground Coffe"), ("NEGRO", "Negro"),
      ("MINERAL", "Mineral"), ("PLUM", "Plum"), ("SAGE GREEN", "Sage Green")]),
    (166, "Tela premium", "Revolution ", "ML",
     _grid(_cols4, [(_px(221), _px(400)), (_px(421), _px(600))]),
     [("WAIKIKI NATURAL", "Waikiki Natural"), ("WAIKIKI SNOW", "Waikiki Snow"), ("OUTRIGGER WHITE", "Outrigger White"), ("OUTRIGGER CREAM", "Outrigger Cream"),
      ("OUTRIGGER ECRU", "Outrigger Ecru"), ("TNT LATTE", "TNT Latte"), ("MAX LINEN", "Max Linen"), ("RICOCHET NATURAL", "Ricochet Natural")]),
    (167, "Tela premium", "", "ML",
     _grid(_cols5, [(_px(175), _px(318)), (_px(350), _px(493)), (_px(525), _px(668))]),
     [("OLIVETO ARENA", "Oliveto Arena"), ("OLIVETO BEIGE", "Oliveto Beige"), ("OLIVETO COBRE", "Oliveto Cobre"), ("OLIVETO SIENA", "Oliveto Siena"), ("OLIVETO CORAL", "Oliveto Coral"),
      ("OLIVETO ORO", "Oliveto Oro"), ("OLIVETO OLIVA", "Oliveto Oliva"), ("TEXEL CAMELLO", "Texel Camello"), ("MANADE SABLE", "Manade Sable"), ("MANADE TAUPE", "Manade Taupe"),
      ("MANADE VERT OLIVE", "Manade Vert Olive"), ("MANADE MORDORE", "Manade Mordore"), ("MANADE CAFE", "Manade Cafe"), ("MANADE CAFE 2", "Manade Cafe 2"), ("MANADE ATHRACITE", "Manade Athracite")]),
    (168, "Piel", "", "M2",
     _grid(_cols3, [(_px(121), _px(300)), (_px(321), _px(500)), (_px(521), _px(700))]),
     [("PIEL TAUPE", "Piel Taupe"), ("PIEL CAFÉ", "Piel Café"), ("PIEL CHOCOLAT", "Piel Chocolat"),
      ("PIEL TABAC", "Piel Tabac"), ("PIEL NEGRA", "Piel Negra"), ("PIEL VACA", "Piel Vaca"),
      ("PIEL BURNT", "Piel Burnt"), ("PIEL BORGOÑA", "Piel Borgoña"), ("PIEL VERDE", "Piel Verde")]),
    (169, "Tela premium", "Sunbrella ", "ML",
     _grid(_cols4, [(_px(221), _px(400)), (_px(421), _px(600))]),
     [("BLEND LINEN", "Blend Linen"), ("ACTION LINEN", "Action Linen"), ("CANVAS FLAX", "Canvas Flax"), ("CANVAS CANVAS", "Canvas Canvas"),
      ("CANVAS NATURAL", "Canvas Natural"), ("CAST PUMICE", "Cast Pumice"), ("SPECTRUM DOVE", "Spectrum Dove"), ("CANVAS ANTIQUE BEIGE", "Canvas Antique Beige")]),
    (170, "Madera", "", "PZA",
     [(_px(93), _px(177), _px(320), _px(405)), (_px(354), _px(178), _px(582), _px(405)),
      (_px(93), _px(445), _px(320), _px(672)), (_px(354), _px(445), _px(582), _px(671))],
     [("ENCINO MEDIO", "Encino medio"), ("ENCINO NEGRO", "Encino negro"), ("ENCINO CHOCOLATE", "Encino chocolate"), ("ENCINO CLARO", "Encino claro")]),
    (171, "Madera", "", "PZA",
     [(_px(97), _px(178), _px(324), _px(405)), (_px(354), _px(178), _px(582), _px(405)),
      (_px(93), _px(445), _px(320), _px(672)), (_px(354), _px(445), _px(582), _px(672))],
     [("NOGAL ACEITE", "Nogal aceite"), ("NOGAL ULTRAMATE", "Nogal ultramate"), ("TEKA (MADERA EXTERIOR)", "Teca"), ("ROSA MORADA", "Rosa morada")]),
    (172, "Piedra", "Piedra ", "M2",
     [(_px(61), _px(311), _px(236), _px(532)), (_px(250), _px(311), _px(425), _px(532)), (_px(439), _px(311), _px(614), _px(532))],
     [("VOLCAN", "Volcán"), ("PIÑÓN", "Piñón"), ("TERRACOTA", "Terracota")]),
]

SWATCH_NOTES = {
    164: "Tapicería base (página 164). Unidad propuesta: metro lineal, pendiente de confirmar.",
    165: "Tapicería piel sintética (página 165). Clasificada en el tipo Piel; NO es piel genuina. Unidad pendiente de confirmar.",
    166: "Tapicería Revolution (página 166): el catálogo indica costo extra sobre el precio base (importe no proporcionado). Telas de alto desempeño.",
    167: "Tapicería premium (página 167): el catálogo indica costo extra sobre el precio base (importe no proporcionado).",
    168: "Tapicería premium piel (página 168): el catálogo indica costo extra sobre el precio base (importe no proporcionado). Unidad pendiente de confirmar.",
    169: "Tela de exterior Sunbrella (página 169): uso exclusivo en muebles de exterior. Clasificación en «Tela premium» PROPUESTA, pendiente de validar por Barbaro.",
    170: "Acabado de madera (página 170).",
    171: "Madera (página 171).",
    172: "Piedra (página 172).",
}

# Materiales mencionados en fichas (sin muestra fotográfica identificable)
REFERENCED_MATERIALS = [
    ("Nogal", "Madera", "PZA", "Madera genérica mencionada en fichas (ej. p. 4, 48, 73-75). Los acabados Nogal aceite y Nogal ultramate se registran por separado."),
    ("Encino", "Madera", "PZA", "Madera genérica mencionada en fichas (ej. p. 23, 34, 50). Los tonos Encino medio/negro/chocolate/claro se registran por separado."),
    ("Roble", "Madera", "PZA", "Mencionado en la ficha del Sillón de acento 014 (p. 38)."),
    ("Cedro", "Madera", "PZA", "Mencionado en la ficha de la Silla 004 (p. 68) y en las especificaciones iniciales."),
    ("Mármol", "Piedra", "M2", "Mencionado en fichas: mármol travertino (p. 112, 113, 119) y mármol marrón emperador (p. 141)."),
    ("Cantera", "Piedra", "M2", "Cantera a elegir en pedestales, tótems, mesas laterales, comedores de exterior y banca exterior 002."),
    ("Acero", "Herrería", "PZA", "Estructura de acero mencionada en fichas (ej. p. 26, 43, 49, 120)."),
    ("Acero inoxidable", "Herrería", "PZA", "Mencionado en fichas (p. 39, 52)."),
    ("Acero — acabado negro", "Herrería", "PZA", "Acabado mencionado en fichas («color café oxidado/rústico o negro»). Pendiente confirmar si es material separado o acabado comercial del acero."),
    ("Acero — acabado café oxidado o rústico", "Herrería", "PZA", "El catálogo usa «café oxidado» y «café rústico». Pendiente confirmar si es material separado o acabado comercial del acero."),
    ("Tejido sintético", "Tejido", "PZA", "Mencionado en fichas (p. 45, 83-85, 93, 94)."),
    ("Rattan sintético", "Tejido", "PZA", "Mencionado en la ficha de la Silla tejida exterior 001 (p. 82)."),
    ("Bejuco", "Tejido", "PZA", "Tejido artesanal con bejuco en respaldo (p. 71, 72)."),
]

# Detección de materiales explícitos en fichas: (patrón sin acentos, material)
WOOD_PATTERNS = [(r"ROSA MORADA|\bRM\b", "Rosa morada"), (r"\bNOGAL\b", "Nogal"), (r"\bENCINO\b", "Encino"),
                 (r"\bTECA\b|\bTEKA\b", "Teca"), (r"\bROBLE\b", "Roble"), (r"\bCEDRO\b", "Cedro")]
OTHER_PATTERNS = [(r"ACERO INOXIDABLE", "Acero inoxidable"), (r"\bACERO\b(?! INOXIDABLE)", "Acero"),
                  (r"TEJIDO SINTETICO", "Tejido sintetico"), (r"RATTAN SINTETICO", "Rattan sintético"), (r"BEJUCO", "Bejuco"),
                  (r"CANTERA", "Cantera"), (r"MARMOL", "Mármol")]
NOTE_PATTERNS = [(r"LATON", "Acabado latón avejentado"), (r"AZULEJO", "Forrada de azulejo, color a elegir"),
                 (r"COBRE", "Detalle en cobre"), (r"HERRERIA", "Herrería (material no especificado)"),
                 (r"SOLERA", "Marco de solera (material no especificado)"), (r"ENCHAPADO", "Enchapado de madera"),
                 (r"PIEDRA DE TU ELECCION|CUBIERTA PIEDRA A ELEGIR|PIEDRA A ELEGIR", "Piedra a elegir"),
                 (r"TRAVERTINO", "Mármol travertino"), (r"MARRON EMPERADOR", "Mármol marrón emperador"),
                 (r"PINTURA ELECTROSTATICA", "Pintura electrostática"), (r"TALLAD", "Talla artesanal"),
                 (r"CARDADO", "Terminado cardado"), (r"ALTO BRU", "Acabado alto brillo (texto original «ALTO BRULLO»)")]

PRICE_RE = re.compile(r"\$\s*([0-9][0-9.,]*)")
WELL_FORMED = re.compile(r"^\d{1,3}(,\d{3})+$|^\d{1,3}$")


def parse_price(raw: str):
    """Devuelve (importe o None, texto original, bien_formado)."""
    m = PRICE_RE.search(raw)
    if not m:
        return None, raw, False
    txt = m.group(1).rstrip(".,")
    if WELL_FORMED.match(txt) and int(txt.replace(",", "")) >= 1000:
        return int(txt.replace(",", "")), "$" + txt, True
    return None, "$" + txt, False


# ---------------------------------------------------------------------------------------------
# Medidas
# ---------------------------------------------------------------------------------------------
N = r"(\d+(?:\.\d+)?)"


def parse_dims(text: str):
    """Interpreta una línea de medidas (metros). Devuelve dict o None."""
    t = fold(text).replace("∅", " Ø ").replace("∅", " Ø ")
    t = re.sub(r"\s+", " ", t)
    d = {}
    m = re.search(r"DIAMETRO:?\s*" + N, t)
    if m:
        return {"diameter": num(m.group(1)), "axes_confirmed": True}
    m = re.search(N + r"\s*Ø\s*X\s*" + N + r"\s*H?", t) or re.search(r"Ø\s*" + N + r"\s*X\s*" + N, t)
    if m:
        return {"diameter": num(m.group(1)), "height": num(m.group(2)), "axes_confirmed": True}
    m = re.search(N + r"\s*X\s*" + N + r"\s*X\s*" + N + r"\s*(H|M)?", t)
    if m:
        d = {"length": num(m.group(1)), "width": num(m.group(2)), "height": num(m.group(3)),
             "axes_confirmed": m.group(4) == "H"}
        if m.group(4) is None:
            d["unit_implicit"] = True
        return d
    m = re.search(N + r"\s*X\s*" + N + r"\s*(M|H)?\b", t)
    if m:
        d = {"length": num(m.group(1)), "width": num(m.group(2)), "axes_confirmed": t.startswith("LARGO")}
        if m.group(3) is None:
            d["unit_implicit"] = True
        if m.group(3) == "H":
            d = {"length": num(m.group(1)), "height": num(m.group(2)), "axes_confirmed": False}
        return d
    return None


def dims_text(d):
    if not d:
        return None
    if d.get("diameter") is not None:
        s = f"Ø {d['diameter']:.2f}"
        if d.get("height") is not None:
            s += f" × {d['height']:.2f} H"
        return s + " m"
    parts = [f"{d[k]:.2f}" for k in ("length", "width", "height") if d.get(k) is not None]
    return " × ".join(parts) + " m"


# ---------------------------------------------------------------------------------------------
# Lectura de páginas
# ---------------------------------------------------------------------------------------------

def page_lines(page):
    out = []
    for b in page.get_text("dict")["blocks"]:
        for l in b.get("lines", []):
            t = norm("".join(s["text"] for s in l["spans"]))
            if t:
                x0, y0, x1, y1 = l["bbox"]
                out.append({"x": round(x0, 1), "y": round(y0, 1), "x1": round(x1, 1), "text": t, "f": fold(t)})
    out.sort(key=lambda l: (l["y"], l["x"]))
    return out


def find_title(lines):
    for l in lines:
        m = TITLE_RE.match(re.sub(r"\s+", " ", l["f"]))
        if m:
            return l, m
    return None, None


def is_layout_a(lines):
    return any(l["f"] == "MADE TO ORDER" for l in lines)


SIZE_LABELS = [
    (r"2 PLAZAS", "2P", "Sofá 2 plazas"),
    (r"3 PLAZAS", "3P", "Sofá 3 plazas"),
    (r"3 PIEZAS", "3PZ", "Sofá 3 piezas"),
    (r"MODULO ESQUINERO", "ESQ", "Módulo esquinero"),
    (r"MODULO CENTRAL", "CEN", "Módulo central"),
    (r"MODULO OTTOMAN", "OTT", "Módulo ottoman"),
    (r"MODULO SUELTO", "MOD", "Módulo suelto (configuración personalizable)"),
    (r"TAMANO GRANDE", "G", "Tamaño grande"),
    (r"TAMANO MEDIANO", "M", "Tamaño mediano"),
    (r"TAMANO CHICO", "C", "Tamaño chico"),
]


def size_of(f):
    for pat, suf, label in SIZE_LABELS:
        if re.search(pat, f):
            return suf, label
    return None, None


def parse_presentations(lines, title_line, layout_a):
    """Lista de presentaciones: {suffix, label, anchor:(x,y), dims, cond (de encabezado), raw}."""
    pres = []
    body = [l for l in lines if l is not title_line and l["f"] not in ("BARBARO INTERIORISMO", "MADE TO ORDER")]
    if layout_a:
        heads = [l for l in body if l["f"].startswith("MEDIDAS") or l["f"].startswith("MODULO SUELTO")]
        for i, h in enumerate(heads):
            if h["f"] == "MEDIDAS MODULAR":
                for sub in body:
                    if sub["y"] > h["y"] and abs(sub["x"] - h["x"]) < 5 and sub["f"].startswith("MODULO "):
                        suf, label = size_of(sub["f"].split(":")[0])
                        pres.append({"suffix": suf, "label": label, "anchor": (sub["x"], sub["y"]),
                                     "dims": parse_dims(sub["f"].split(":", 1)[1]), "cond": None, "raw": [sub["text"]]})
                continue
            nxt = min([o["y"] for o in heads if o["y"] > h["y"] and abs(o["x"] - h["x"]) < 5] + [9999])
            below = [l for l in body if h["y"] < l["y"] < nxt and abs(l["x"] - h["x"]) < 5]
            length = next((num(m.group(1)) for l in below if (m := re.match(r"LARGO:\s*" + N, l["f"]))), None)
            width = next((num(m.group(1)) for l in below if (m := re.match(r"ANCHO:\s*" + N, l["f"]))), None)
            suf, label = size_of(h["f"])
            cond = None
            m = re.search(r"\(([^)]*)\)", h["text"])
            if m:
                cond = norm(m.group(1))
            dims = None
            if length is not None or width is not None:
                dims = {"length": length, "width": width, "axes_confirmed": True}
            pres.append({"suffix": suf, "label": label or "Presentación única", "anchor": (h["x"], h["y"]), "dims": dims,
                         "cond": cond, "raw": [h["text"]] + [l["text"] for l in below if "$" not in l["text"]]})
        # Camas y cabeceras: INDIVIDUAL / QUEEN / KING sin medidas
        if not heads:
            for l in body:
                if l["f"] in ("INDIVIDUAL", "QUEEN", "KING"):
                    pres.append({"suffix": {"INDIVIDUAL": "IND", "QUEEN": "QUEEN", "KING": "KING"}[l["f"]],
                                 "label": {"INDIVIDUAL": "Individual", "QUEEN": "Queen", "KING": "King"}[l["f"]],
                                 "anchor": (l["x"], l["y"]), "dims": None, "cond": None, "raw": [l["text"]]})
        return pres

    # Fichas enmarcadas (páginas 23-154)
    for l in body:
        f = l["f"]
        if re.match(r"^LARGO:?\s*" + N + r"\s*X", f):
            d = parse_dims(f.replace("LARGO", "LARGO "))
            d["axes_confirmed"] = True
            pres.append({"suffix": f"{int(round(d['length'] * 100))}", "label": f"Largo {d['length']:.2f} m",
                         "anchor": (l["x"], l["y"]), "dims": d, "cond": None, "raw": [l["text"]]})
        elif f.startswith("TAMANO "):
            suf, label = size_of(f)
            dl = next((o for o in body if o["y"] > l["y"] and abs(o["x"] - l["x"]) < 6 and parse_dims(o["f"])), None)
            pres.append({"suffix": suf, "label": label, "anchor": (l["x"], l["y"]),
                         "dims": parse_dims(dl["f"]) if dl else None, "cond": None, "raw": [l["text"]] + ([dl["text"]] if dl else [])})
    if pres:
        return pres
    for l in body:
        f = l["f"]
        if re.match(r"^OPCION LONGITUD", f):
            for v in re.findall(r"(\d+(?:\.\d+)?)\s*M", f):
                ln = num(v)
                pres.append({"suffix": f"{int(round(ln * 100))}", "label": f"Longitud {ln:.2f} m", "anchor": (l["x"], l["y"]),
                             "dims": {"length": ln, "axes_confirmed": True}, "cond": None, "raw": [l["text"]]})
            return pres
    dim_lines = []
    for l in body:
        f = l["f"]
        if "$" in f:
            continue
        if re.match(r"^(M?EDIDAS?|REFERENCIA)\s*:", f) or re.match(r"^" + N + r"\s*(Ø|∅|X)", f) or re.match(r"^Ø", f):
            content = f.split(":", 1)[1] if ":" in f else f
            if re.search(r"\d", content):
                dim_lines.append((l, content))
    if len(dim_lines) > 1:
        for l, content in dim_lines:
            d = parse_dims(content)
            suf = "X".join(str(int(round(d[k] * 100))) for k in ("length", "width") if d and d.get(k) is not None) if d else None
            pres.append({"suffix": suf, "label": f"Medidas {dims_text(d)}", "anchor": (l["x"], l["y"]),
                         "dims": d, "cond": None, "raw": [l["text"]]})
        return pres
    if dim_lines:
        l, content = dim_lines[0]
        special = None
        d = None
        if re.search(r"\bY\b", content):     # set nesting: dos piezas en una línea
            special = norm(l["text"].split(":", 1)[-1])
        else:
            d = parse_dims(content)
        pres.append({"suffix": None, "label": "Presentación única", "anchor": (l["x"], l["y"]), "dims": d,
                     "special": special, "cond": None, "raw": [l["text"]]})
        return pres
    return [{"suffix": None, "label": "Presentación única", "anchor": None, "dims": None, "cond": None, "raw": []}]


def parse_prices(lines):
    out = []
    for l in lines:
        if "$" not in l["text"]:
            continue
        for seg in [s for s in l["text"].split("|") if "$" in s]:
            pre = norm(seg.split("$", 1)[0]).rstrip(":").strip()
            value, original, ok = parse_price(seg)
            out.append({"x": l["x"], "y": l["y"], "condition": pre or None, "value": value,
                        "original_text": norm(seg), "price_text": original, "well_formed": ok})
    return out


def assign_prices(pres, prices):
    """Asocia cada precio a una presentación: misma fila; si no, la más cercana encima en la columna."""
    result = {i: [] for i in range(len(pres))}
    unassigned = []
    anchored = [i for i, p in enumerate(pres) if p["anchor"]]
    for pr in prices:
        if len(pres) == 1:
            result[0].append(pr)
            continue
        same_row = [i for i in anchored if abs(pres[i]["anchor"][1] - pr["y"]) <= 4]
        if len(same_row) == 1:
            result[same_row[0]].append(pr)
            continue
        col = [i for i in anchored if abs(pres[i]["anchor"][0] - pr["x"]) < 40 and pres[i]["anchor"][1] <= pr["y"] + 4]
        if col:
            result[max(col, key=lambda i: pres[i]["anchor"][1])].append(pr)
        else:
            unassigned.append(pr)
    return result, unassigned


# ---------------------------------------------------------------------------------------------
# Materiales identificados en la ficha
# ---------------------------------------------------------------------------------------------

def identify_materials(lines, title_line):
    text = " / ".join(l["f"] for l in lines if l is not title_line and l["f"] not in ("BARBARO INTERIORISMO", "MADE TO ORDER"))
    found, notes = [], []
    woods = []
    for pat, name in WOOD_PATTERNS:
        if re.search(pat, text) and name not in woods:
            woods.append(name)
    alt = len(woods) > 1
    for w in woods:
        found.append({"material": w, "role": "Madera", "alternative_group": "MADERA" if alt else None})
    for pat, name in OTHER_PATTERNS:
        if re.search(pat, text):
            canonical = {"Tejido sintetico": "Tejido sintético"}.get(name, name)
            if not any(f["material"] == canonical for f in found):
                role = {"Acero": "Herrería", "Acero inoxidable": "Herrería", "Cantera": "Piedra", "Mármol": "Piedra"}.get(canonical, "Tejido")
                found.append({"material": canonical, "role": role, "alternative_group": None})
    if any(f["material"] == "Acero" for f in found) and re.search(r"NEGRO", text) and re.search(r"OXIDADO|RUSTICO", text):
        for fin in ("Acero — acabado negro", "Acero — acabado café oxidado o rústico"):
            found.append({"material": fin, "role": "Acabado de herrería", "alternative_group": "ACABADO_ACERO"})
    for pat, note in NOTE_PATTERNS:
        if re.search(pat, text):
            notes.append(note)
    upholstery = None
    if re.search(r"TAPICERIA EXCLUSIVAMENTE PIEL|TAPICERIA EN PIEL|PIEL (COLOR )?A ELEGIR", text):
        upholstery = "Piel a elegir"
    elif re.search(r"TELAS DE EXTERIOR|APTA PARA EXTERIOR|TAPICERIA PARA EXTERIOR", text):
        upholstery = "Tela de exterior a elegir (selección Sunbrella, p. 169)"
    elif "TAPICERIA DE ASIENTO A ELEGIR" in text:
        upholstery = "Tapicería de asiento a elegir"
    elif "TAPICERIA A ELEGIR" in text:
        upholstery = "Tapicería a elegir"
    if "REFERENCIA PIEL DE VACA" in text:
        notes.append("Referencia visual: piel de vaca")
    return found, notes, upholstery


# ---------------------------------------------------------------------------------------------
# Imágenes
# ---------------------------------------------------------------------------------------------
CROP_A = pymupdf.Rect(0, 66, 810, 494)     # fotografía superior (sofás, camas): sin encabezado ni textos
CROP_B = pymupdf.Rect(116, 113, 694, 777)  # fotografía enmarcada (páginas 23-154)


def save_jpeg(pix: pymupdf.Pixmap, path: Path):
    img = Image.open(io.BytesIO(pix.tobytes("png"))).convert("RGB")
    if max(img.size) > MAX_SIDE:
        img.thumbnail((MAX_SIDE, MAX_SIDE), Image.LANCZOS)  # conserva proporciones
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, "JPEG", quality=JPEG_QUALITY, optimize=True, progressive=True)
    return img.size


def crop_product(page, layout_a, path):
    rect = CROP_A if layout_a else CROP_B
    pix = page.get_pixmap(matrix=pymupdf.Matrix(PRODUCT_ZOOM, PRODUCT_ZOOM), clip=rect)
    return save_jpeg(pix, path)


def crop_swatch(page, cell, label_words, path):
    x0, y0, x1, y1 = cell
    label_top = min([w[1] for w in label_words] + [y1])
    rect = pymupdf.Rect(x0 + 1, y0 + 1, x1 - 1, max(y0 + 20, label_top - 4))
    pix = page.get_pixmap(matrix=pymupdf.Matrix(SWATCH_ZOOM, SWATCH_ZOOM), clip=rect)
    return save_jpeg(pix, path)


# ---------------------------------------------------------------------------------------------
# Programa principal
# ---------------------------------------------------------------------------------------------

def main():
    if len(sys.argv) != 3:
        print(__doc__)
        sys.exit(2)
    sys.stdout.reconfigure(encoding="utf-8")
    pdf, out = Path(sys.argv[1]), Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    doc = pymupdf.open(pdf)
    report = {"source_document": SOURCE_DOCUMENT, "page_count": doc.page_count, "pages": [], "warnings": [],
              "repeated_codes": [], "notes": []}
    products, references = [], []
    seen_base = {}

    for pno in range(1, doc.page_count + 1):
        page = doc[pno - 1]
        lines = page_lines(page)
        title_line, m = find_title(lines)
        entry = {"page": pno, "kind": None, "title": None, "text": [l["text"] for l in lines]}
        report["pages"].append(entry)
        if pno in {s[0] for s in SWATCH_PAGES}:
            entry["kind"] = "MATERIAL_SAMPLES"
            continue
        if not m:
            entry["kind"] = {1: "COVER", 173: "CONTACT", 174: "COMMERCIAL_TERMS", 175: "WARRANTY_AND_CARE"}.get(pno, "OTHER")
            continue
        entry["kind"] = "PRODUCT"
        kind_txt, number, rest = m.group(1), m.group(2), norm(m.group(3).lstrip("-– ").strip())
        cat, prefix = next((c, p) for pat, c, p in TITLE_RULES if pat == kind_txt)
        title = norm(title_line["text"])
        entry["title"] = title
        layout_a = is_layout_a(lines)
        if "CONFIGURACION MODULAR" in fold(rest):
            prefix = "SOF-MOD"
        variant = None
        if fold(rest) == "TELA":
            variant = "TEL"
        elif fold(rest) == "PIEL":
            variant = "PIE"
        base = f"{prefix}-{number}"
        key = base + (f"-{variant}" if variant else "")
        if key in seen_base:
            # Mismo código impreso en dos páginas (ej. BANCO 003): se distingue por la tapicería.
            body = fold(" ".join(l["text"] for l in lines))
            v2 = "PIE" if re.search(r"PIEL (COLOR )?A ELEGIR", body) else "TEL"
            first = seen_base[key]
            report["repeated_codes"].append({"code": title, "pages": [first["page"], pno],
                                             "resolution": f"Se distinguen como {key}-{first['variant_guess']} (p. {first['page']}) y {key}-{v2} (p. {pno}) por la tapicería indicada."})
            for p in products:
                if p["page"] == first["page"]:
                    p["code"] = p["code"].replace(key, f"{key}-{first['variant_guess']}", 1)
                    p["image"] = p["image"].replace(slug(key), slug(f"{key}-{first['variant_guess']}"))
                    p["flags"].append(f"Código «{title}» repetido en páginas {first['page']} y {pno}.")
            for r in references:
                if r["source_page"] == first["page"]:
                    r["product_code"] = r["product_code"].replace(key, f"{key}-{first['variant_guess']}", 1)
            old_img = out / "images" / "products" / f"{slug(key)}.jpg"
            if old_img.exists():
                old_img.replace(out / "images" / "products" / f"{slug(key)}-{first['variant_guess'].lower()}.jpg")
            key = f"{key}-{v2}"
            dup_flag = f"Código «{title}» repetido en páginas {first['page']} y {pno}."
        else:
            body = fold(" ".join(l["text"] for l in lines))
            seen_base[key] = {"page": pno, "variant_guess": "PIE" if re.search(r"PIEL (COLOR )?A ELEGIR", body) else "TEL"}
            dup_flag = None

        image_rel = f"products/{slug(key)}.jpg"
        crop_product(page, layout_a, out / "images" / image_rel)

        pres = parse_presentations(lines, title_line, layout_a)
        prices = parse_prices(lines)
        assigned, unassigned = assign_prices(pres, prices)
        # Encabezados con la misma presentación y medidas (ej. SOFÁ 003: 2 plazas «NOGAL + TELA» y
        # 2 plazas «ENCINO Y RM + TELA») son UNA presentación con varias referencias comerciales.
        merged, merged_prices = [], []
        for i, p in enumerate(pres):
            for pr in assigned[i]:
                pr.setdefault("head_cond", p["cond"])
            twin = next((j for j, q in enumerate(merged) if q["suffix"] == p["suffix"] and p["suffix"] and q["dims"] == p["dims"]), None)
            if twin is None:
                merged.append(dict(p, cond=None if p["cond"] else None, raw=list(p["raw"])))
                merged_prices.append(list(assigned[i]))
            else:
                merged[twin]["raw"] += p["raw"]
                merged_prices[twin] += assigned[i]
        pres, assigned = merged, dict(enumerate(merged_prices))
        materials, notes, upholstery = identify_materials(lines, title_line)
        if variant == "TEL":
            upholstery = "Tela a elegir"
        elif variant == "PIE":
            upholstery = "Piel a elegir"

        # sufijos repetidos → se agrega el largo (ej. SOF-004-3P-250 / SOF-004-3P-300)
        counts = {}
        for p in pres:
            counts[p["suffix"]] = counts.get(p["suffix"], 0) + 1
        page_flags = []
        if unassigned:
            page_flags.append("Precios sin presentación identificable: " + ", ".join(u["original_text"] for u in unassigned))
        if fold(title).startswith("ESCITORIO"):
            page_flags.append("Posible error tipográfico en el título: «ESCITORIO» (se interpreta como Escritorio).")
        if any(l["f"].startswith("EDIDAS") for l in lines):
            page_flags.append("Posible error tipográfico: «EDIDAS» en lugar de «MEDIDAS».")
        if any("DOLIDA" in l["f"] for l in lines):
            page_flags.append("Posible error tipográfico: «MADERA DÓLIDA» (se interpreta como madera sólida).")
        if any("ALTO BRULLO" in l["f"] for l in lines):
            page_flags.append("Posible error tipográfico: «ALTO BRULLO» (¿alto brillo?).")
        if any("MEDIDA DIAMETRO PERSONALIZABLE" in l["f"] for l in lines) and any("REFERENCIA:" in l["f"] and " X " in l["f"] for l in lines):
            page_flags.append("La ficha dice «medida diámetro personalizable» pero su referencia es rectangular (largo × ancho).")
        if dup_flag:
            page_flags.append(dup_flag)

        for i, p in enumerate(pres):
            suffix = p["suffix"]
            if suffix and counts[suffix] > 1 and suffix in ("2P", "3P") and p["dims"] and p["dims"].get("length"):
                suffix = f"{suffix}-{int(round(p['dims']['length'] * 100))}"
            code = key + (f"-{suffix}" if suffix else "")
            d = p["dims"] or {}
            flags = list(page_flags)
            pending = []
            if not p["dims"] and not p.get("special"):
                pending.append("Pendiente de confirmar medidas")
                flags.append("Sin medidas en el catálogo.")
            if d and not d.get("axes_confirmed", True):
                flags.append("El catálogo publica las medidas como pares sin indicar ejes; se propone largo × ancho, pendiente de revisión.")
            if d.get("unit_implicit"):
                flags.append("Medida publicada sin unidad; se interpreta en metros.")
            if p.get("special"):
                flags.append("Medidas de un set de varias piezas; se conservan como texto: " + p["special"])
            # Mismo largo en 2 y 3 plazas (SOFÁ MODULAR 011)
            if suffix and suffix.startswith("3P") and any(o is not p and o["suffix"] == "2P" and o["dims"] and d and o["dims"].get("length") == d.get("length") for o in pres):
                flags.append("El catálogo publica el mismo largo para 2 y 3 plazas; posible error tipográfico.")
            alt_woods = [mm for mm in materials if mm["alternative_group"] == "MADERA"]
            if alt_woods:
                flags.append("Maderas alternativas (" + ", ".join(mm["material"] for mm in alt_woods) + "): no se suman, se elige una.")
            refs = []
            for pr in assigned[i]:
                cond = pr["condition"] or pr.get("head_cond")
                if cond is None and variant:
                    cond = {"TEL": "TELA", "PIE": "PIEL"}[variant]
                status = "EXTRACTED" if pr["well_formed"] else "PENDING_CONFIRMATION"
                note = None
                if not pr["well_formed"]:
                    note = f"Importe con formato irregular «{pr['price_text']}». No se corrigió automáticamente; confirmar con Barbaro."
                    flags.append(f"Precio ambiguo «{pr['original_text']}» (pendiente de confirmación).")
                refs.append({
                    "product_code": code, "source_document": SOURCE_DOCUMENT, "source_page": pno,
                    "original_catalog_code": title, "presentation_label": p["label"],
                    "material_condition": cond, "reference_price_mxn": pr["value"], "original_text": pr["original_text"],
                    "tax_included": False, "verification_status": status, "source_notes": note,
                })
            if not refs:
                pending.append("Pendiente de confirmar precio de catálogo")
                flags.append("Sin precio publicado para esta presentación.")
            elif any(r["reference_price_mxn"] is None for r in refs):
                pending.append("Pendiente de confirmar precio de catálogo")
            references.extend(refs)
            custom = None
            ref_dim = CUSTOM_REFERENCE.get(cat)
            if ref_dim and not code.startswith(CUSTOM_EXCLUDED_PREFIXES) and d.get("length"):
                custom = {"enabled": True, "reference_dimension": ref_dim, "method": "PROPORTIONAL", "proposal": True}
            elif cat == "COM" and d.get("diameter") and any("PERSONALIZABLE" in l["f"] for l in lines):
                custom = {"enabled": True, "reference_dimension": "DIAMETER", "method": "PROPORTIONAL", "proposal": True}
            pending += ["Pendiente de seleccionar materiales", "Pendiente de indicar cantidades", "Pendiente de configurar costos"]
            products.append({
                "code": code, "category_code": cat, "category": CATEGORIES[cat],
                "original_catalog_code": title, "page": pno, "presentation_label": p["label"],
                "dimensions": {"unit": "m", "length": d.get("length"), "width": d.get("width"), "height": d.get("height"),
                               "diameter": d.get("diameter"), "text": dims_text(p["dims"]) or p.get("special"),
                               "axes_confirmed": bool(d.get("axes_confirmed", False)) if d else False},
                "original_text": p["raw"],
                "materials_identified": materials, "upholstery": upholstery, "notes": notes,
                "manufacturing": GENERAL_MANUFACTURING,
                "custom_dimensions": custom,
                "image": image_rel,
                "image_note": ("Fotografía del modelo completo; no representa exactamente cada módulo individual."
                               if "-MOD-" in code and suffix in ("ESQ", "CEN", "OTT", "MOD") else
                               "Fotografía compartida por las presentaciones del modelo." if len(pres) > 1 else None),
                "batch": 1 if code in FIRST_BATCH else 2,
                "flags": sorted(set(flags), key=flags.index),
                "pending": sorted(set(pending), key=pending.index),
            })
        # para renombrar si aparece el mismo código en otra página
        if not dup_flag:
            seen_base[key]["image"] = image_rel

    # Precios verificados contra las tablas revisadas: se marca VERIFIED en validate-catalog.py
    codes = [p["code"] for p in products]
    dups = sorted({c for c in codes if codes.count(c) > 1})
    if dups:
        report["warnings"].append("Códigos duplicados tras la extracción: " + ", ".join(dups))
    missing_first = sorted(FIRST_BATCH - set(codes))
    if missing_first:
        report["warnings"].append("Códigos de la primera tanda no encontrados en el PDF: " + ", ".join(missing_first))

    # ---------------- Materiales
    materials = []
    for pno, mtype, prefix, unit, cells, names in SWATCH_PAGES:
        page = doc[pno - 1]
        words = page.get_text("words")
        for cell, (label, name) in zip(cells, names):
            x0, y0, x1, y1 = cell
            inside = [w for w in words if x0 <= (w[0] + w[2]) / 2 <= x1 and y0 <= (w[1] + w[3]) / 2 <= y1]
            pdf_words = [re.sub(r"[^A-Z0-9]", "", fold(w[4])) for w in sorted(inside, key=lambda w: (round(w[1]), w[0]))]
            pdf_label = " ".join(w[4] for w in sorted(inside, key=lambda w: (round(w[1]), w[0])))
            want = [t for t in (re.sub(r"[^A-Z0-9]", "", fold(x)) for x in label.split()) if t]
            it = iter(pdf_words)
            match = all(any(w == t for w in it) for t in want)  # la etiqueta impresa aparece completa y en orden
            extra = [w for w in pdf_words if w and w not in want]
            if match and extra:
                report["notes"].append(f"p. {pno}: la celda «{label}» contiene además texto oculto en el PDF ({' '.join(extra)}); "
                                       "visualmente sólo se muestra la etiqueta impresa.")
            full = prefix + name
            img = f"materials/{slug(full) if slug(full).startswith(slug(mtype)) else slug(mtype) + '-' + slug(full)}.jpg"
            crop_swatch(page, cell, inside, out / "images" / img)
            if not match:
                report["warnings"].append(f"p. {pno}: la etiqueta del PDF «{pdf_label}» no coincide con «{label}».")
            materials.append({
                "name": full, "type": mtype, "unit_code": unit, "unit_confirmed": False,
                "source_page": pno, "original_label": label, "image": img if match else None,
                "image_verified": match, "classification_pending": pno == 169,
                "source_notes": SWATCH_NOTES[pno] + (" Grafía original «TEKA»." if label.startswith("TEKA") else ""),
            })
    for name, mtype, unit, note in REFERENCED_MATERIALS:
        materials.append({"name": name, "type": mtype, "unit_code": unit, "unit_confirmed": False, "source_page": None,
                          "original_label": None, "image": None, "image_verified": False,
                          "classification_pending": name.startswith("Acero — "), "source_notes": note})
    report["notes"].append("Página 167: el texto del PDF contiene «BUTTERMILK» y «CHOCOLATE» ocultos; visualmente la página muestra 15 muestras "
                           "(Oliveto, Texel y Manade) y ninguna con esas etiquetas. Buttermilk y Chocolate se registran sólo como Tela estándar (p. 164).")
    report["notes"].append("Página 170: el texto del PDF contiene «ROSA MORADA» oculto; la muestra visible de Rosa morada está en la página 171.")
    report["notes"].append("Las fotografías se recortan del render de la página (las imágenes incrustadas usan máscaras y recortes); "
                           "el PDF original es la fuente y este script regenera los archivos de forma determinista.")

    names = [(m["type"], m["name"].lower()) for m in materials]
    if len(names) != len(set(names)):
        report["warnings"].append("Materiales duplicados por tipo y nombre.")

    # ---------------- Condiciones comerciales (p. 174-175): texto fiel
    report["commercial_terms_text"] = {p: report["pages"][p - 1]["text"] for p in (1, 173, 174, 175)}

    # ---------------- Conteos
    report["counts"] = {
        "pages": doc.page_count,
        "product_pages": sum(1 for e in report["pages"] if e["kind"] == "PRODUCT"),
        "material_sample_pages": sum(1 for e in report["pages"] if e["kind"] == "MATERIAL_SAMPLES"),
        "products": len(products),
        "products_first_batch": sum(1 for p in products if p["batch"] == 1),
        "products_next_batch": sum(1 for p in products if p["batch"] == 2),
        "price_references": len(references),
        "price_references_pending_confirmation": sum(1 for r in references if r["verification_status"] == "PENDING_CONFIRMATION"),
        "products_without_price": sum(1 for p in products if "Pendiente de confirmar precio de catálogo" in p["pending"]),
        "products_without_dimensions": sum(1 for p in products if "Pendiente de confirmar medidas" in p["pending"]),
        "materials": len(materials),
        "materials_with_verified_image": sum(1 for m in materials if m["image_verified"]),
        "product_images": len({p["image"] for p in products}),
        "categories_with_products": sorted({p["category_code"] for p in products}),
        "categories_without_products": sorted(set(CATEGORIES) - {p["category_code"] for p in products}),
    }

    def dump(name, data):
        (out / name).write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    dump("catalog-products.json", {"source_document": SOURCE_DOCUMENT, "categories": CATEGORIES,
                                   "general_manufacturing": GENERAL_MANUFACTURING, "products": products})
    dump("catalog-materials.json", {"source_document": SOURCE_DOCUMENT, "materials": materials})
    dump("catalog-price-references.json", {"source_document": SOURCE_DOCUMENT,
                                           "notice": "Precios comerciales publicados, sin IVA. Son referencias históricas del catálogo: NO son costos de fabricación ni precios fijos activos.",
                                           "references": references})
    dump("catalog-extraction-report.json", report)
    print(json.dumps(report["counts"], ensure_ascii=False, indent=2))
    for w in report["warnings"]:
        print("ADVERTENCIA:", w)


if __name__ == "__main__":
    main()
