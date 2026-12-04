# Producto base personalizable (tercera iteración)

Cambios acordados con la clienta en diciembre de 2026. Migración: `V14__product_configurator.sql` (se aplica después de V12 · precisión del porcentaje y V13 · métodos de costo y precio).
Pruebas: `flows/ConfiguratorIntegrationTest` (11 escenarios) y `pricing/IntegratedMethodsTest` (6, integración con los métodos de costo y precio). Total del backend: 124.

## 1. Modelo

| Tabla | Para qué |
|---|---|
| `product_labor` | Mano de obra fija del producto. Conceptos: `CARPENTRY`, `UPHOLSTERY` u `OTHER`. Cada uno lleva su importe y un proveedor opcional. Al cotizar se muestra el concepto («Mano de obra de tapicería»), nunca el nombre del proveedor. |
| `product_options` | Opción personalizable: `FABRIC`, `WOOD` o `MATERIAL`. Hay dos formas de costearla. `CONSUMPTION` multiplica la cantidad por el precio vigente del material. `PER_PRODUCT` usa el importe de ese material para este mueble. Cada opción tiene un material predeterminado y puede ser obligatoria. |
| `product_option_types` | Tipos de material permitidos (p. ej. Tela estándar + Tela premium). |
| `product_option_materials` | Lista explícita de materiales compatibles e importe por mueble. Si existe, restringe la lista. |
| `quotation_item_components` / `order_item_components` | Copia histórica de lo que se cotizó: mano de obra, opción elegida, flete y emplaye. El pedido copia la de la cotización sin recalcular. |
| `material_price_changes` | Bitácora de cambios de precio. Fuentes: `V12_MIGRATION`, `BULK_UPDATE`… |
| `migration_notes` | Todo lo que la migración no pudo resolver con certeza. |

Columnas nuevas:

| Tabla | Columnas |
|---|---|
| `products` | `pricing_mode`, `base_price`, `freight_adjustable`, `packaging_adjustable` |
| `material_types` | `standard_price`, `bulk_pricing` |
| `suppliers` | `service_type` |
| `stored_files` | `content_hash` |

## 2. Reglas de cálculo (`PricingEngine`)

- **Costo** = mano de obra fija + materiales fijos + opciones elegidas + emplaye y flete incluidos.
  - La opción elegida **sustituye** a la predeterminada; nunca se suman dos telas.
- **Modalidades**
  - `COST_PLUS`: precio = costo con la estrategia de ganancia, que puede ser la del producto o la general.
  - `BASE_PLUS_OPTIONS`: precio = precio base + estrategia aplicada a la diferencia (costo elegido − costo de la configuración predeterminada).
  - `FIXED_PRICE`: el precio no cambia con la personalización.
- **Flete y emplaye.** Cada uno es «incluido en el precio» o «cargo aparte», nunca ambos.
  - Sólo se pueden ajustar en la partida si el producto lo permite.
  - Si no lo permite y llega un importe distinto, la API responde 422 (`FREIGHT_LOCKED` / `PACKAGING_LOCKED`).
- **Medidas especiales.** Con el método por componentes, la mano de obra fija no se escala.
- **Pendientes que bloquean la cotización:**
  - Mano de obra sin importe.
  - Material elegido sin precio.
  - Opción obligatoria sin elegir.
  - Precio base faltante.
- **Ejemplo verificado** (sofá con 10 ML de tela, carpintería $6,000, tapicería $3,500, incremento de 50 %):

  | Tela | Importe de la tela | Precio de venta |
  |---|---|---|
  | Estándar ($500/ML) | $5,000 | $21,750 |
  | Premium ($1,000/ML) | $10,000 | $29,250 |

  La mano de obra sigue en $9,500 en ambos casos.

## 3. Seguridad

| Qué | Permiso requerido |
|---|---|
| Capturar importes de mano de obra y costos por mueble | `PRICING_MANAGE` |
| Ver importes internos | `COSTS_VIEW` |

- **Sin `PRICING_MANAGE`:** los importes de mano de obra se conservan. Si se intenta cambiarlos, la API responde 403.
- **Sin `COSTS_VIEW`:** no se reciben importes internos, ni en el configurador ni en el detalle de la partida.
- **Validación al cotizar:** la API valida que cada opción pertenezca al producto y que el material sea compatible y esté activo. Si se envía una mano de obra distinta a la registrada, responde 422 `FIXED_LABOR_LOCKED`.
- **Precio manual por partida:** requiere `PRICING_MANAGE` y queda marcado en la copia histórica.
- **Herramienta de precio por tipo:** requiere `PRICING_MANAGE` + `SETTINGS_MANAGE`. Sólo para tipos con `bulk_pricing`. La piel no está habilitada.

## 4. Endpoints nuevos

| Método | Ruta | Uso |
|---|---|---|
| GET | `/api/v1/pricing/configurator/{productId}` | Mano de obra (bloqueada), opciones con candidatos (fotografía, precio por unidad, importe, diferencia de precio), flete y emplaye. |
| POST | `/api/v1/pricing/calculate` | Ahora acepta `selections[]`, `freightAmount` y `packagingAmount`. |
| POST | `/api/v1/pricing/composition-preview` | Ahora acepta `labor[]`, `options[]`, `pricingMode` y `basePrice`. |
| GET | `/api/v1/material-types/{id}/bulk-price?price=&unit=` | Vista previa: materiales afectados, excluidos y sin cambio. |
| POST | `/api/v1/material-types/{id}/bulk-price` | Aplica el cambio con `{price, unit, expectedAffected}`. Responde 409 si el universo cambió desde la vista previa. |
| GET | `/api/v1/materials/review` | Resumen por tipo, pendientes y notas de las migraciones. |
| GET | `/api/v1/products/consolidation-report` | Posibles productos duplicados. Sólo se informan; no se borra nada. |

Cambios en peticiones existentes:

- **Producto** (`POST` / `PATCH /products`): acepta `labor[]`, `options[]`, `pricingMode`, `basePrice`, `freightAdjustable`, `packagingAdjustable` e `images[]`.
- **Partida de cotización:** acepta `selections[]`, `freightAmount`, `packagingAmount`, `manualUnitPrice` y `fixedLabor[]` (opcional, para verificación).

## 5. Datos migrados (V14)

Verificado contra una copia de la base local de desarrollo:

| Cambio | Registros |
|---|---|
| Telas estándar cambiadas a $500/ML | 21 |
| Telas premium cambiadas a $1,000/ML | 24 |
| Registros con precio o unidad modificados (cada uno queda en `material_price_changes`) | 45 |
| Telas Sunbrella premium excluidas por clasificación pendiente (reportadas) | 8 |

- **Composición.** Carpintería y tapicería pasaron a mano de obra fija. Telas y maderas pasaron a opciones personalizables, con el material actual como predeterminado, el mismo consumo y el mismo importe.
- **Cantera.** Se creó el tipo vacío, sin variedades ni precios.
- **Miguel / Félix.** Sólo se les asigna servicio si existe exactamente un proveedor con ese nombre; si no, queda en `migration_notes`.
- **No se tocaron:** pieles, maderas, herrería y cantera; tampoco las cotizaciones ni los pedidos emitidos.

En producción, los conteos reales quedan en `migration_notes` y `material_price_changes` y se consultan en *Materiales → Revisión del catálogo*.

## 6. Fotografías

- **En el navegador:** se valida el tipo (JPG/PNG/WebP, ≤ 25 MB) y la imagen se comprime con canvas (lado mayor ≤ 2400 px, calidad 0.85).
- **Carga:** se sube con avance y la tarjeta permite reintentar, reemplazar, quitar, ordenar y elegir la principal.
- **En la API:** calcula la huella SHA-256 del archivo. Si la misma imagen ya está registrada para producto, reutiliza el registro.
- **Miniaturas:** con Cloudinary se entrega `thumbUrl` (`c_fill,w_480,h_360,q_auto,f_auto`).
- **Guardado:** la ficha envía `images[]` al guardar y la API sincroniza la galería del producto.

## 7. Integración con los métodos de costo y precio (V12/V13)

Las dos implementaciones conviven; ninguna sustituye a la otra.

**Costo de fabricación**
- Se suman: mano de obra fija, presupuestos (según el método de costo), materiales que cuentan y opciones elegidas.
- Los materiales `INCLUDED` (ya incluidos en un presupuesto) o `INFORMATIVE` no se suman.
- **Con costo manual:** sólo suman los materiales con importe manual. La mano de obra fija y las opciones siempre suman.
- **Con costo del proveedor como referencia:** la mano de obra y los materiales fijos son informativos; las opciones sí suman.

**Precio de venta, por orden de prioridad**
1. Precio especial de la partida (autorizado).
2. Precio de venta manual (`price_method = MANUAL`).
3. Modalidad del producto:
   - **Calculado:** estrategia de ganancia.
   - **Precio fijo:** se comporta como precio manual con el precio fijo como importe.
   - **Precio base + ajustes:** precio base + estrategia aplicada a la diferencia de costo.

Con precio manual o fijo, los costos pendientes sólo generan advertencia (ganancia no disponible). Con precio calculado o base + ajustes, bloquean.

**Flete y emplaye**
- **Independientes:** cada uno con su modalidad y ajustable por partida si el producto lo permite.
- **«Flete y emplaye» combinado (V13):** un solo importe, nunca se divide ni se suma otra vez.

**Sin duplicados al guardar el producto.** Se rechaza registrar el mismo concepto dos veces:
- Mano de obra de carpintería o tapicería junto con un material fijo de ese tipo que sí suma.
- Mano de obra junto con un presupuesto activo de un proveedor del mismo servicio.
- Un material que es a la vez fijo y personalizable.
- Un proveedor de flete o emplaye registrado como mano de obra.

**Partida de cotización**
- Conserva por separado:
  - La personalización de V13: sustitución de materiales, consumos, presupuestos, precio especial (`pricing_overrides`).
  - La de V14: opciones elegidas, flete y emplaye ajustados, precio manual (componentes históricos).
- Al pasar a pedido, la configuración se copia sin recalcular.

**Migración V14 sobre productos editados después de V13.** Sólo pasan a mano de obra u opciones los renglones de composición que hoy suman al costo; los demás quedan como materiales fijos y se reportan en `migration_notes`.
