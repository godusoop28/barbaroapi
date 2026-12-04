# Motor de costos y precios

> **Tercera iteración (V12):** mano de obra fija, opciones personalizables (tela, madera) y modalidades de precio. Ver `CONFIGURADOR_PRODUCTO.md`.

Implementación: `barbaroapi/src/main/java/com/barbaro/api/pricing/PricingEngine.java` (función pura, sin acceso a base de datos ni evaluación de fórmulas). Pruebas: `PricingEngineTest` (36 casos).

## Conceptos

| Concepto | Dónde se configura |
|---|---|
| **Costo base** | Producto o, si existe, el tamaño elegido |
| **Componentes** | Desglose opcional del costo base (madera, tapicería, mano de obra, piedra…) |
| **Consumo** | Cantidad de material por característica y tamaño (ej. 11 m de tela en 3 plazas), indicando si el costo base ya incluye el material estándar |
| **Regla** | Qué le pasa al costo cuando se elige una opción, material o rango comercial |
| **Estrategia de ganancia** | Incremento sobre costo o margen sobre venta (global o por producto) |
| **Precio especial** | Precio o costo autorizado para una configuración exacta |

## Madera y carpintería: precio del carpintero por mueble

La madera (y el servicio de carpintería) **no** se costea por cantidad × precio unitario ni por pieza. El carpintero da
un precio por cada mueble, y ese precio varía según el mueble. Por eso:

- El tipo de material tiene `cost_basis`: `PER_PRODUCT` para Madera y Carpintería, `PER_UNIT` para los demás.
- En la composición de cada producto, el material `PER_PRODUCT` guarda `product_cost` (precio del carpintero para ese
  mueble) y no lleva cantidad. Vacío = **pendiente** (nunca $0): el producto queda «pendiente de configuración de costos».
- El importe es exactamente ese precio. No se le aplican reglas por unidad ni el precio por unidad del material.
- Medidas personalizadas: con el método A (proporcional) se ajusta el costo total; con el método B (por componentes) el
  precio del carpintero se escala con el factor del material (lineal o superficie) y no cambia si es «fijo».
- Sólo quien tiene `PRICING_MANAGE` captura o modifica el precio del carpintero; para los demás se conserva.
- Las composiciones capturadas antes por cantidad se conservaron (nota V11 en `migration_notes`) y pueden cambiarse a
  «Precio del carpintero» desde Editar → Materiales.

## Tipos de regla

| Tipo | Cálculo |
|---|---|
| Incremento porcentual | `% × costo base` o `% × componente` (ej. sólo madera) |
| Incremento fijo | `+ importe` |
| Por unidad consumida | `importe × consumo` (valida la unidad: m, m², pza…) |
| % sobre precio del material | `% × precio unitario del material estándar × consumo` |
| Sustitución de material | Si el estándar está incluido: `consumo × (precio elegido − precio estándar)`; si no: `consumo × precio elegido` |
| Reemplazar componente | `nuevo importe − componente actual` |
| Sin incremento | `0` (la opción es válida y no cambia el precio) |

### Resolución y conflictos

Para cada opción elegida se buscan reglas cuyo objetivo sea la **opción**, su **material** o su **rango comercial**, con alcance **global**, **producto** o **producto + tamaño**. Gana el nivel más específico (tamaño > producto > global; opción > material > rango). En el mismo nivel, varias reglas sólo se aplican si todas son *acumulables*. La API **impide guardar** reglas no acumulables que choquen en el mismo alcance y el motor bloquea el cálculo si encuentra una ambigüedad.

Si una característica marcada como *afecta el precio* no tiene regla para la opción elegida (y no es el material estándar incluido), la configuración queda **incompleta** y no puede cotizarse.

## Secuencia

1. Producto y tamaño → costo base (o precio fijo en modo “precio comercial fijo”).
2. Componentes y consumos del tamaño.
3. Validación de opciones (obligatorias, permitidas, activas, combinaciones restringidas).
4. Sustituciones de material / reemplazos de componente.
5. Incrementos fijos y variables.
6. Costo de fabricación = base + costos especiales + sustituciones + incrementos.
7. Embalaje y flete según modalidad: **incluido en costo** (lleva margen), **cargo independiente** (se cobra aparte en la cotización, sin margen) o **absorbido** (reduce la utilidad, no se cobra).
8. Costo total.
9. Precio de venta: `costo × (1 + %)` (incremento) o `costo ÷ (1 − %)` (margen, < 100 %). En modo precio fijo: precio fijo + ajustes de características, sin margen.
10. Descuento autorizado (permiso `QUOTATIONS_DISCOUNT`, máximo configurable).
11. IVA.
12. Importe final.

## Caso ilustrativo (prueba automatizada)

Costo base $20,000 · nogal +15 % sobre costo base = $3,000 · tela premium 11 m × $350 = $3,850 · flete $1,000 y embalaje $500 incluidos → **costo total $28,350** · incremento 50 % → **$42,525.00** · descuento 5 % → **$40,398.75** · IVA 16 % **$6,463.80** · **total $46,862.55**.

## Política de redondeo (única)

- Cálculos intermedios: `BigDecimal` escala 4, `HALF_UP`.
- Importes comerciales (precio unitario, partidas, descuentos, IVA, totales, anticipos): escala 2, `HALF_UP`.
- Partida: `round2(precio × cantidad)`; descuento de partida sobre ese importe.
- Descuento general sobre la suma neta de partidas (nunca sobre el bruto) → no se duplica.
- IVA = `round2(base × tasa)` a nivel documento. El PDF y la pantalla muestran exactamente los valores guardados por la API.

## Conservación histórica

Cada partida guarda nombre, código, opciones, medidas, imagen, precio, costo y desglose (snapshot). Cambiar materiales o reglas **no** altera cotizaciones emitidas. Los borradores conservan su precio hasta usar **Actualizar precios**, que informa los cambios.

## Valores pendientes

Los porcentajes, precios por metro, consumos, costos y estrategia de ganancia **reales** deben proporcionarlos Barbaro (ver [PENDIENTES_CLIENTE.md](PENDIENTES_CLIENTE.md)). En producción la estrategia de ganancia inicia **vacía**: los productos “a partir del costo” no se pueden cotizar hasta definirla.
