# Carga económica desde «Precios Barbaro Files - 2026»

Herramienta **interna** (no es la importación para usuarios finales): `scripts/excel_economics.py`.
Convierte el archivo de precios de Barbaro en presupuestos de proveedores, materiales y precios de
cada producto con el modelo de la migración V13 (método de costo + método de precio independientes).

## Qué hace

| Paso | Comando | Efecto |
|---|---|---|
| 1. Simulación | `plan` | Lee el Excel (fórmulas **y** valores; nunca ejecuta macros), empareja cada bloque con un producto del catálogo y escribe `plan.json` + `reporte.md`. No toca ninguna base de datos. |
| 2. Script | `sql` | Genera `aplicar.sql` con los bloques en estado `READY`. **La herramienta nunca lo ejecuta.** |
| 3. Aplicación | `psql` | Una persona autorizada revisa y ejecuta el script dentro de una transacción. |

```bash
# 1. Simulación (opcional --products: exportación JSON de GET /api/v1/products para marcar qué códigos existen)
python scripts/excel_economics.py plan "Precios Barbaro Files - 2026.xlsx" --out build/economia --products productos.json
# 2. Script para revisar
python scripts/excel_economics.py sql build/economia/plan.json --out build/economia/aplicar.sql
```

## Reglas de interpretación

| En el archivo | Se registra como |
|---|---|
| Nombre de persona (Miguel, Abraham, Don Cruz…) | **Proveedor** + concepto «Presupuesto de proveedor» con su importe. Sólo el nombre: sin teléfono, RFC, dirección ni especialidad. |
| «Miguel + piel», «Miguel (incluye piel)» | Proveedor Miguel; concepto «Presupuesto de proveedor (incluye piel)»; texto original en notas. |
| Flete / Felte | Costo de flete del producto (incluido en el costo). |
| Emplaye / Empaque | Costo de embalaje del producto. |
| Flete y emplaye | **Importe combinado** (`logistics_cost`), no se divide. |
| Tela N m / `=500*10` | Material «Tela estándar · precio base», 10 m calculados a $500 (si la fórmula coincide con el precio de referencia). Si no coincide: importe manual del mueble. |
| Sunbrella, Piel, Vivo | Igual que tela, con su material (Sunbrella, Piel, Tela para vivos). |
| Material, Bona, Herrajes, Patas, Inox, Laca, Mosaico N cajas | Concepto de costo **sin proveedor** (`MATERIAL`). Mosaico `=1334*3` → 3 × $1,334. |
| Marmoles Verona | Concepto «Mármol (Mármoles Verona)»; el comercio se anota, no se crea como proveedor. |
| Mano de obra | Concepto de fabricación sin proveedor. |
| Precio numérico | **Precio establecido** (`price_method = MANUAL`, fuente `FILE`). La estrategia ×1.5 queda para el precio sugerido. |
| Precio `=L11*1.3` | **Precio automático** con incremento de 30 %. |

Nunca se crean proveedores llamados Tela, Flete, Emplaye, Empaque, etc. Los posibles duplicados
(«Migue» / «Miguel», «Moi» / «Moises») se reportan pero **no se fusionan**.

Método de costo resultante: `MIXED` cuando hay presupuestos y tela calculada; `MANUAL` cuando sólo hay importes.

## Estados de cada bloque

* `READY`: se incluye en el script.
* `CONFLICT`: la suma del desglose no coincide con el costo del archivo, o el precio es menor al costo.
* `INCOMPLETE`: falta precio, costos o algún importe.
* `VARIANT`: otra fila del mismo producto (otra tela/piel/precio). Se toma la de menor precio como base; las variantes requieren decidir la presentación.
* `UNMATCHED`: no hay un producto equivalente claro (medidas que el catálogo no tiene, o varias presentaciones posibles).

## Trazabilidad e idempotencia

* Cada concepto lleva `source_reference = xlsx:<archivo>#<hoja>!R<fila>`; el producto lleva `economic_source` («archivo · hoja filas a-b») y `cost_validation = FILE_PENDING_VALIDATION`.
* El script usa `on conflict (product_id, source_reference)`: ejecutarlo dos veces no duplica nada. Un concepto que ya fue validado (editado) en la aplicación **no se sobrescribe**.
* Antes de modificar, copia los registros afectados a `excel_bk_products`, `excel_bk_product_materials` y `excel_bk_product_cost_items`.
* Las líneas heredadas de la carga anterior («Mano de obra · X», «Costo de proveedor (sin desglose)», insumos) se sustituyen por presupuestos; cualquier otro material capturado se conserva y se lista en la verificación.
* Si un material de tela ya existe, se respeta su precio vigente; la verificación muestra los que difieren del archivo.

## Aplicar la carga validada (requiere autorización explícita)

1. Revisar `reporte.md` (incidencias, variantes, proveedores) y corregir el archivo si hace falta.
2. Respaldar la base (Render → PostgreSQL → *Backups*, o `pg_dump`).
3. Ejecutar sin confirmar:
   ```bash
   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f aplicar.sql
   ```
   El script termina con la transacción abierta y dos consultas de verificación.
4. Revisar las consultas: materiales ajenos al archivo y precios de material distintos.
5. Escribir `commit;` (o `rollback;` para descartar).
6. En la aplicación, revisar productos con «Del archivo · por validar»; al editar un concepto queda confirmado.

## Validación realizada

En una base de prueba con todas las migraciones (V1–V13), los 179 productos `READY`, líneas heredadas
de la carga anterior y un proveedor existente con otro formato de nombre:

* El script corre dos veces sin errores ni duplicados (303 conceptos).
* El proveedor existente se reutiliza.
* Costo total, método de costo, método de precio y precio establecido coinciden en 179/179 productos con el archivo.
* Los casos de aceptación A–H del archivo están cubiertos por `CostAndPriceMethodsTest.ExcelAcceptance`.
