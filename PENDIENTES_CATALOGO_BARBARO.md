# Pendientes del catálogo Barbaro

Generado por `scripts/pending-report.py` a partir de la extracción del documento **CATÁLOGO BARBARO CON PRECIOS.pdf** (175 páginas). Nada de lo listado se corrigió en silencio: cada punto conserva su página de origen y requiere confirmación de Barbaro.

## Resumen de la extracción

| Concepto | Cantidad |
|---|---|
| Páginas analizadas | 175 |
| Páginas de producto | 162 |
| Páginas de muestras de materiales | 9 |
| Productos/presentaciones extraídos | 236 |
| Primera tanda (preparada para carga) | 98 |
| Siguiente tanda (preparada, no incluida en la primera carga) | 138 |
| Referencias de precio publicadas | 196 |
| Precios ambiguos (pendientes de confirmación) | 1 |
| Presentaciones sin precio publicado | 53 |
| Presentaciones sin medidas | 30 |
| Materiales | 93 |
| Materiales con fotografía verificada | 80 |
| Fotografías de producto (una por ficha) | 162 |
| Categorías sin productos en el PDF | BAR, CUA |

## Estado de la carga

- **Render PostgreSQL:** primera tanda CARGADA el 3 de diciembre de 2026, con autorización de Barbaro y respaldo previo (`pg_dump`): 98 productos, 93 materiales, 106 referencias de precio, 62 materiales mencionados y 1 condición comercial nueva («Cuidados»). La siguiente tanda (138 presentaciones) NO se ha cargado.
- **Fotografías:** por indicación de Barbaro, la carga se hizo SIN fotografías. No se ha subido ninguna imagen a Cloudinary; las fotografías existen sólo localmente en `data/catalog/images/`.
- **Condiciones comerciales:** «Anticipo y liquidación», «Garantía» y «Fabricación y tiempo de entrega» ya tenían texto en producción y se conservaron; «Condiciones de entrega» (marcador provisional) se reemplazó por el texto del catálogo.
- **Todos los productos** quedan *pendientes de configuración de costos*: el catálogo no contiene costos, consumos, márgenes ni proveedores.

## Productos sin precio publicado (52)

| Código | Código original | Presentación | Página | Tanda |
|---|---|---|---|---|
| SOF-MOD-007-ESQ | SOFÁ 007 - CONFIGURACIÓN MODULAR | Módulo esquinero | 9 | 1 |
| SAC-018 | SILLÓN DE ACENTO 018 | Presentación única | 42 | 1 |
| ESP-005 | ESPEJO 005 | Presentación única | 99 | 2 |
| MCE-005 | MESA DE CENTRO 005 | Presentación única | 115 | 2 |
| MCE-008 | MESA DE CENTRO 008 | Presentación única | 118 | 2 |
| MCE-009 | MESA DE CENTRO 009 | Presentación única | 119 | 2 |
| MLA-002 | MESA LATERAL 002 | Presentación única | 121 | 2 |
| MLA-003 | MESA LATERAL 003 | Presentación única | 122 | 2 |
| MLA-004 | MESA LATERAL 004 | Presentación única | 123 | 2 |
| MLA-005 | MESA LATERAL 005 | Presentación única | 124 | 2 |
| MLA-006 | MESA LATERAL 006 | Presentación única | 125 | 2 |
| COM-004 | MESA COMEDOR 004 | Presentación única | 144 | 2 |
| CRE-001-300 | CREDENZA 001 | Longitud 3.00 m | 148 | 2 |
| CRE-001-250 | CREDENZA 001 | Longitud 2.50 m | 148 | 2 |
| CRE-001-200 | CREDENZA 001 | Longitud 2.00 m | 148 | 2 |
| CRE-002-300 | CREDENZA 002 | Longitud 3.00 m | 149 | 2 |
| CRE-002-250 | CREDENZA 002 | Longitud 2.50 m | 149 | 2 |
| CRE-002-200 | CREDENZA 002 | Longitud 2.00 m | 149 | 2 |
| CRE-003-300 | CREDENZA 003 | Longitud 3.00 m | 150 | 2 |
| CRE-003-250 | CREDENZA 003 | Longitud 2.50 m | 150 | 2 |
| CRE-003-200 | CREDENZA 003 | Longitud 2.00 m | 150 | 2 |
| CRE-004 | CREDENZA 004 | Presentación única | 151 | 2 |
| CRE-005 | CREDENZA 005 | Presentación única | 152 | 2 |
| ESC-001 | ESCITORIO 001 | Presentación única | 153 | 2 |
| ESC-002 | ESCITORIO 002 | Presentación única | 154 | 2 |
| CAM-001-IND | CAMA 001 | Individual | 155 | 2 |
| CAM-001-QUEEN | CAMA 001 | Queen | 155 | 2 |
| CAM-001-KING | CAMA 001 | King | 155 | 2 |
| CAM-002-IND | CAMA 002 | Individual | 156 | 2 |
| CAM-002-QUEEN | CAMA 002 | Queen | 156 | 2 |
| CAM-002-KING | CAMA 002 | King | 156 | 2 |
| CAM-003-IND | CAMA 003 | Individual | 157 | 2 |
| CAM-003-QUEEN | CAMA 003 | Queen | 157 | 2 |
| CAM-003-KING | CAMA 003 | King | 157 | 2 |
| CAM-004-IND | CAMA 004 | Individual | 158 | 2 |
| CAM-004-QUEEN | CAMA 004 | Queen | 158 | 2 |
| CAM-004-KING | CAMA 004 | King | 158 | 2 |
| CAM-005-IND | CAMA 005 | Individual | 159 | 2 |
| CAM-005-QUEEN | CAMA 005 | Queen | 159 | 2 |
| CAM-005-KING | CAMA 005 | King | 159 | 2 |
| CAM-006-IND | CAMA 006 | Individual | 160 | 2 |
| CAM-006-QUEEN | CAMA 006 | Queen | 160 | 2 |
| CAM-006-KING | CAMA 006 | King | 160 | 2 |
| CAM-007-IND | CAMA 007 | Individual | 161 | 2 |
| CAM-007-QUEEN | CAMA 007 | Queen | 161 | 2 |
| CAM-007-KING | CAMA 007 | King | 161 | 2 |
| CAM-CAB-001-IND | CABECERA 001 | Individual | 162 | 2 |
| CAM-CAB-001-QUEEN | CABECERA 001 | Queen | 162 | 2 |
| CAM-CAB-001-KING | CABECERA 001 | King | 162 | 2 |
| CAM-CAB-002-IND | CABECERA 002 | Individual | 163 | 2 |
| CAM-CAB-002-QUEEN | CABECERA 002 | Queen | 163 | 2 |
| CAM-CAB-002-KING | CABECERA 002 | King | 163 | 2 |

## Productos sin medidas (30)

| Código | Código original | Presentación | Página |
|---|---|---|---|
| SOF-MOD-013-MOD | SOFÁ MODULAR 013 | Módulo suelto (configuración personalizable) | 15 |
| SAC-018 | SILLÓN DE ACENTO 018 | Presentación única | 42 |
| ESC-002 | ESCITORIO 002 | Presentación única | 154 |
| CAM-001-IND | CAMA 001 | Individual | 155 |
| CAM-001-QUEEN | CAMA 001 | Queen | 155 |
| CAM-001-KING | CAMA 001 | King | 155 |
| CAM-002-IND | CAMA 002 | Individual | 156 |
| CAM-002-QUEEN | CAMA 002 | Queen | 156 |
| CAM-002-KING | CAMA 002 | King | 156 |
| CAM-003-IND | CAMA 003 | Individual | 157 |
| CAM-003-QUEEN | CAMA 003 | Queen | 157 |
| CAM-003-KING | CAMA 003 | King | 157 |
| CAM-004-IND | CAMA 004 | Individual | 158 |
| CAM-004-QUEEN | CAMA 004 | Queen | 158 |
| CAM-004-KING | CAMA 004 | King | 158 |
| CAM-005-IND | CAMA 005 | Individual | 159 |
| CAM-005-QUEEN | CAMA 005 | Queen | 159 |
| CAM-005-KING | CAMA 005 | King | 159 |
| CAM-006-IND | CAMA 006 | Individual | 160 |
| CAM-006-QUEEN | CAMA 006 | Queen | 160 |
| CAM-006-KING | CAMA 006 | King | 160 |
| CAM-007-IND | CAMA 007 | Individual | 161 |
| CAM-007-QUEEN | CAMA 007 | Queen | 161 |
| CAM-007-KING | CAMA 007 | King | 161 |
| CAM-CAB-001-IND | CABECERA 001 | Individual | 162 |
| CAM-CAB-001-QUEEN | CABECERA 001 | Queen | 162 |
| CAM-CAB-001-KING | CABECERA 001 | King | 162 |
| CAM-CAB-002-IND | CABECERA 002 | Individual | 163 |
| CAM-CAB-002-QUEEN | CABECERA 002 | Queen | 163 |
| CAM-CAB-002-KING | CABECERA 002 | King | 163 |

## Precios ambiguos (1)

| Código | Texto original | Página | Observación |
|---|---|---|---|
| SOF-007-2P | PIEL SINTÉTICA: $37,00 MXN | 8 | Importe con formato irregular «$37,00». No se corrigió automáticamente; confirmar con Barbaro. |

## Códigos repetidos en el catálogo

- «BANCO 003» aparece en las páginas 90, 91. Se distinguen como BCO-003-TEL (p. 90) y BCO-003-PIE (p. 91) por la tapicería indicada.

## Materiales sin unidad confirmada y sin costo

Los 93 materiales se registran con **precio pendiente** (nunca $0) y **unidad propuesta pendiente de confirmar**.

| Tipo | Cantidad | Unidad propuesta | Materiales |
|---|---|---|---|
| Tela estándar | 20 | ML | Dove, Parchment, Buttermilk, Curry, Chocolate, Moss, Siena Linen, Siena Ivory, Corbett Coral, Corbett Dune, Oxford Camel, Beloved Army Green, Beloved Wood, Beloved Beige, Beloved Flax, Beloved Black, Talisker Clay, Vivacity Shadow, Talisker Taupe, Talisker Steel Blue |
| Piel | 18 | M2 | Piel sintética — Burnt Camel, Piel sintética — Dapple, Piel sintética — Caramel, Piel sintética — Truffle, Piel sintética — Ground Coffe, Piel sintética — Negro, Piel sintética — Mineral, Piel sintética — Plum, Piel sintética — Sage Green, Piel Taupe, Piel Café, Piel Chocolat, Piel Tabac, Piel Negra, Piel Vaca, Piel Burnt, Piel Borgoña, Piel Verde |
| Tela premium | 31 | ML | Revolution Waikiki Natural, Revolution Waikiki Snow, Revolution Outrigger White, Revolution Outrigger Cream, Revolution Outrigger Ecru, Revolution TNT Latte, Revolution Max Linen, Revolution Ricochet Natural, Oliveto Arena, Oliveto Beige, Oliveto Cobre, Oliveto Siena, Oliveto Coral, Oliveto Oro, Oliveto Oliva, Texel Camello, Manade Sable, Manade Taupe, Manade Vert Olive, Manade Mordore, Manade Cafe, Manade Cafe 2, Manade Athracite, Sunbrella Blend Linen, Sunbrella Action Linen, Sunbrella Canvas Flax, Sunbrella Canvas Canvas, Sunbrella Canvas Natural, Sunbrella Cast Pumice, Sunbrella Spectrum Dove, Sunbrella Canvas Antique Beige |
| Madera | 12 | PZA | Encino medio, Encino negro, Encino chocolate, Encino claro, Nogal aceite, Nogal ultramate, Teca, Rosa morada, Nogal, Encino, Roble, Cedro |
| Piedra | 5 | M2 | Piedra Volcán, Piedra Piñón, Piedra Terracota, Mármol, Cantera |
| Herrería | 4 | PZA | Acero, Acero inoxidable, Acero — acabado negro, Acero — acabado café oxidado o rústico |
| Tejido | 3 | PZA | Tejido sintético, Rattan sintético, Bejuco |

Materiales sin fotografía de muestra (13): Nogal, Encino, Roble, Cedro, Mármol, Cantera, Acero, Acero inoxidable, Acero — acabado negro, Acero — acabado café oxidado o rústico, Tejido sintético, Rattan sintético, Bejuco. Se registran porque las fichas los mencionan expresamente; su muestra queda pendiente.

Clasificaciones por validar:

- **Telas de exterior Sunbrella (p. 169):** se propusieron dentro de *Tela premium* porque no existe un tipo independiente de tela de exterior. Barbaro debe confirmar su clasificación y rango.
- **Piel sintética (p. 165):** clasificada en el tipo *Piel* con el prefijo «Piel sintética — ». No es piel genuina y no debe recibir el costo de piel natural.
- **Acero — acabado negro / acabado café oxidado o rústico:** confirmar si son materiales distintos o acabados comerciales del acero. El catálogo usa tanto «café oxidado» como «café rústico».
- **Teca:** el catálogo usa la grafía «TEKA (MADERA EXTERIOR)» en la muestra (p. 171) y «TECA» en las fichas. Se normalizó como «Teca».
- **Maderas genéricas vs. acabados:** «Nogal» y «Encino» (genéricos, mencionados en fichas) se registran aparte de los acabados *Nogal aceite/ultramate* y *Encino medio/negro/chocolate/claro*.
- **Rattan sintético y Bejuco** (tipo Tejido) se registraron porque aparecen en fichas (p. 71, 72, 82).

## Productos con alternativas de fabricación no resueltas (18)

Las maderas alternativas NO se suman: se elige una por fabricación. Ningún producto tiene composición de materiales cargada.

| Código | Página | Maderas alternativas |
|---|---|---|
| SOF-003-2P | 4 | Rosa morada, Nogal, Encino |
| SOF-003-3P | 4 | Rosa morada, Nogal, Encino |
| SOF-MOD-012-ESQ | 14 | Rosa morada, Nogal, Encino |
| SOF-MOD-012-CEN | 14 | Rosa morada, Nogal, Encino |
| TAB-005 | 63 | Rosa morada, Nogal, Encino |
| MCE-005 | 115 | Rosa morada, Nogal, Encino |
| CRE-001-300 | 148 | Rosa morada, Nogal, Encino |
| CRE-001-250 | 148 | Rosa morada, Nogal, Encino |
| CRE-001-200 | 148 | Rosa morada, Nogal, Encino |
| CRE-002-300 | 149 | Rosa morada, Nogal, Encino |
| CRE-002-250 | 149 | Rosa morada, Nogal, Encino |
| CRE-002-200 | 149 | Rosa morada, Nogal, Encino |
| CRE-003-300 | 150 | Rosa morada, Nogal, Encino |
| CRE-003-250 | 150 | Rosa morada, Nogal, Encino |
| CRE-003-200 | 150 | Rosa morada, Nogal, Encino |
| CRE-005 | 152 | Rosa morada, Nogal, Encino |
| ESC-001 | 153 | Rosa morada, Nogal, Encino |
| ESC-002 | 154 | Rosa morada, Nogal, Encino |

- **Sofá 003 (p. 4):** la diferencia publicada de $3,000 entre «Nogal + tela» y «Encino o rosa morada + tela» NO se convirtió en una regla general del nogal. Confirmar si es exclusiva del producto o una regla reutilizable.
- **Sofá modular 012 (p. 14):** publica precios «Nogal + tela» y «Encino + tela» por módulo (siguiente tanda).

## Fotografías de módulos que corresponden a conjuntos completos (24)

No existen fotografías individuales de cada módulo. Se reutiliza la fotografía del conjunto como referencia visual del modelo; no se generaron imágenes ficticias.

| Código | Página | Fotografía del conjunto |
|---|---|---|
| SOF-MOD-007-ESQ | 9 | products/sof-mod-007.jpg |
| SOF-MOD-007-CEN | 9 | products/sof-mod-007.jpg |
| SOF-MOD-007-OTT | 9 | products/sof-mod-007.jpg |
| SOF-MOD-012-ESQ | 14 | products/sof-mod-012.jpg |
| SOF-MOD-012-CEN | 14 | products/sof-mod-012.jpg |
| SOF-MOD-013-MOD | 15 | products/sof-mod-013.jpg |
| SOF-MOD-014-ESQ | 16 | products/sof-mod-014.jpg |
| SOF-MOD-014-CEN | 16 | products/sof-mod-014.jpg |
| SOF-MOD-014-OTT | 16 | products/sof-mod-014.jpg |
| SOF-MOD-015-ESQ | 17 | products/sof-mod-015.jpg |
| SOF-MOD-015-CEN | 17 | products/sof-mod-015.jpg |
| SOF-MOD-015-OTT | 17 | products/sof-mod-015.jpg |
| SOF-MOD-016-ESQ | 18 | products/sof-mod-016.jpg |
| SOF-MOD-016-CEN | 18 | products/sof-mod-016.jpg |
| SOF-MOD-016-OTT | 18 | products/sof-mod-016.jpg |
| SOF-MOD-017-ESQ | 19 | products/sof-mod-017.jpg |
| SOF-MOD-017-CEN | 19 | products/sof-mod-017.jpg |
| SOF-MOD-017-OTT | 19 | products/sof-mod-017.jpg |
| SOF-MOD-018-ESQ | 20 | products/sof-mod-018.jpg |
| SOF-MOD-018-CEN | 20 | products/sof-mod-018.jpg |
| SOF-MOD-018-OTT | 20 | products/sof-mod-018.jpg |
| SOF-MOD-019-ESQ | 21 | products/sof-mod-019.jpg |
| SOF-MOD-019-CEN | 21 | products/sof-mod-019.jpg |
| SOF-MOD-019-OTT | 21 | products/sof-mod-019.jpg |

## Medidas con ejes por confirmar (86)

Las fichas enmarcadas publican pares «A × B» sin indicar ejes. Se propuso largo × ancho y se conserva el texto original. Afecta, entre otros, a: SOF-MOD-018-ESQ, SOF-MOD-018-CEN, SOF-MOD-018-OTT, SAC-001-TEL, SAC-001-PIE, SAC-002, SAC-003-TEL, SAC-003-PIE, SAC-004, SAC-005, SAC-006, SAC-007, SAC-008, SAC-009, SAC-010, SAC-011, SAC-012, SAC-013, SAC-014, SAC-015, SAC-016, SAC-017, SAC-EXT-001, SAC-EXT-002, SAC-EXT-003, SAC-EXT-004, TAB-001, TAB-002, TAB-003, TAB-004, TAB-005, TAB-006, SIL-001, SIL-002, SIL-003, SIL-004, SIL-005, SIL-006, SIL-007, SIL-008….

## Diferencias entre condiciones comerciales

- El sistema traía condiciones provisionales (migración V7) con «6 a 8 semanas»; el catálogo (p. 1 y 174) indica **8 a 10 semanas** a partir de la confirmación del anticipo. La carga reemplaza los textos provisionales sólo si nadie los editó; si fueron editados, conserva el texto del usuario y lo reporta como conflicto.
- El catálogo escribe «BÁRBARO INTERIORISMO» (con acento) en la página 174; el sistema usa **Barbaro Interiorismo** sin acento por instrucción de la clienta.
- Condiciones provisionales sin texto oficial en el catálogo: «Naturaleza de la madera» y «Cambios en dimensiones y acabados» siguen marcadas como pendientes de validar.
- No se recibió el documento **Especificaciones.pdf** en esta sesión: no se contrastaron sus condiciones con las del catálogo. Pendiente de revisar.
- La entrega gratuita aplica sólo en la Zona Metropolitana de Guadalajara hasta primer nivel: el flete NO se configuró en cero para todos los productos.

## Reglas de precio todavía no proporcionadas

- Costo extra de **tapicería Revolution** (p. 166), **tapicería premium** (p. 167) y **piel premium** (p. 168): el catálogo indica un costo adicional sin importe ni porcentaje.
- Diferencia entre **piel sintética / tela base** y **piel genuina** (Sofá 007, 008 y módulos): se conservan como referencias, no como regla.
- Diferencia por **madera** (Sofá 003, Sofá modular 012).
- **Piedra** en mesas de centro 002 y 003: «cotización varía dependiendo de la piedra».
- Costos unitarios de todos los materiales, consumos por producto, carpintería, tapicería, flete, embalaje y margen comercial.

## Otras observaciones del documento

- p. 13 · SOFÁ MODULAR 011: El catálogo publica el mismo largo para 2 y 3 plazas; posible error tipográfico.
- p. 62 · TABURETE 004: Medida publicada sin unidad; se interpreta en metros.
- p. 63 · TABURETE 005: Medida publicada sin unidad; se interpreta en metros.
- p. 73 · SILLA 009: Posible error tipográfico: «EDIDAS» en lugar de «MEDIDAS».
- p. 78 · SILLA 014: Medida publicada sin unidad; se interpreta en metros.
- p. 93 · BANCO 005: Medida publicada sin unidad; se interpreta en metros.
- p. 94 · BANCO 006: Medida publicada sin unidad; se interpreta en metros.
- p. 100 · ESPEJO 006: Posible error tipográfico: «ALTO BRULLO» (¿alto brillo?).
- p. 117 · MESA DE CENTRO 007: Medidas de un set de varias piezas; se conservan como texto: 0.80 X 0.43 H Y 0.45 X 0.55 H
- p. 118 · MESA DE CENTRO 008: Medida publicada sin unidad; se interpreta en metros.
- p. 119 · MESA DE CENTRO 009: Medida publicada sin unidad; se interpreta en metros.
- p. 144 · MESA COMEDOR 004: Posible error tipográfico: «MADERA DÓLIDA» (se interpreta como madera sólida).
- p. 145 · MESA COMEDOR 005: La ficha dice «medida diámetro personalizable» pero su referencia es rectangular (largo × ancho).
- p. 153 · ESCITORIO 001: Posible error tipográfico en el título: «ESCITORIO» (se interpreta como Escritorio).
- p. 154 · ESCITORIO 002: Posible error tipográfico en el título: «ESCITORIO» (se interpreta como Escritorio).
- p. 167: la celda «OLIVETO OLIVA» contiene además texto oculto en el PDF (BUTTERMILK); visualmente sólo se muestra la etiqueta impresa.
- p. 167: la celda «MANADE SABLE» contiene además texto oculto en el PDF (CHOCOLATE); visualmente sólo se muestra la etiqueta impresa.
- p. 170: la celda «ENCINO CHOCOLATE» contiene además texto oculto en el PDF (ROSA MORADA); visualmente sólo se muestra la etiqueta impresa.
- p. 171: la celda «TEKA (MADERA EXTERIOR)» contiene además texto oculto en el PDF (ROSA MORADA); visualmente sólo se muestra la etiqueta impresa.
- Página 167: el texto del PDF contiene «BUTTERMILK» y «CHOCOLATE» ocultos; visualmente la página muestra 15 muestras (Oliveto, Texel y Manade) y ninguna con esas etiquetas. Buttermilk y Chocolate se registran sólo como Tela estándar (p. 164).
- Página 170: el texto del PDF contiene «ROSA MORADA» oculto; la muestra visible de Rosa morada está en la página 171.
- Las fotografías se recortan del render de la página (las imágenes incrustadas usan máscaras y recortes); el PDF original es la fuente y este script regenera los archivos de forma determinista.
- p. 116 · MESA DE CENTRO 006: la presentación 1.50 × 0.40 m publica $22,800 y la de 1.50 × 0.90 m $16,800 (la más pequeña es más cara). Verificar.
- Categorías **Cuadros** y **Barbaritos**: el PDF no incluye productos; se conservan vacías.

## Cómo continuar

1. Confirmar con Barbaro los puntos anteriores (precios ambiguos, medidas, clasificaciones y reglas).
2. Capturar en el sistema el precio unitario y la unidad de cada material (Catálogo → Materiales).
3. En cada producto: Editar → seleccionar los materiales de fabricación y sus cantidades (la pestaña «Catálogo» muestra las referencias publicadas y los materiales mencionados).
4. Definir la estrategia de ganancia (Configuración) y las reglas de precio por material.
5. Cargar la siguiente tanda: `scripts/seed-catalog.sh simulate all` y, con autorización, `load all --images`.
