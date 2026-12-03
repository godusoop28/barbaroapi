# Carga inicial del catálogo real de Barbaro

Fuente: **CATÁLOGO BARBARO CON PRECIOS.pdf** (175 páginas). No existe pantalla de importación: la carga se hace
con herramientas internas, de forma reproducible, idempotente y transaccional.

## Archivos

| Archivo | Contenido |
|---|---|
| `scripts/extract-catalog.py` | Extrae texto (con coordenadas) y fotografías del PDF → `data/catalog/` |
| `scripts/validate-catalog.py` | Valida los archivos (incluye las tablas revisadas de sofás, módulos, sillones y bancas) |
| `scripts/pending-report.py` | Genera `PENDIENTES_CATALOGO_BARBARO.md` |
| `scripts/seed-catalog.sh` | Ejecuta la carga (simulación o real) |
| `data/catalog/catalog-products.json` | 236 productos/presentaciones con medidas (m), materiales mencionados, página y tanda |
| `data/catalog/catalog-materials.json` | 93 materiales (precio pendiente, unidad por confirmar) |
| `data/catalog/catalog-price-references.json` | 196 precios publicados **como referencia** (sin IVA) |
| `data/catalog/catalog-extraction-report.json` | Clasificación de las 175 páginas, texto, advertencias y conteos |
| `data/catalog/images/products/` | 162 fotografías reales recortadas (una por ficha, compartida entre presentaciones) |
| `data/catalog/images/materials/` | 80 muestras reales recortadas y verificadas |
| `src/main/java/com/barbaro/api/catalog/` | `CatalogSeedService` (carga) y `CatalogSeedRunner` (comando) |
| Migración `V10__catalog_references.sql` | Tablas de referencias del catálogo (sólo crea tablas) |

## Reglas que respeta la carga

- Los precios publicados se guardan en `catalog_price_references`. **Nunca** se usan como costo, precio fijo, costo de
  proveedor ni regla comercial. Los productos quedan *PENDIENTE DE CONFIGURACIÓN DE COSTOS*.
- No inventa cantidades, costos, márgenes ni proveedores. Los materiales nuevos quedan con precio `NULL` (pendiente).
- Los materiales mencionados en una ficha se guardan en `catalog_product_materials` (referencia), **no** en la composición
  de fabricación. Las maderas alternativas se agrupan y no se suman.
- Lo existente no se modifica: productos por código, materiales por tipo + nombre, categorías por código/nombre.
  Sólo se agregan registros faltantes y referencias de catálogo. Las condiciones comerciales provisionales de V7 se
  reemplazan sólo si conservan su texto original; si alguien las editó, se respetan y se reportan como conflicto.
- No crea cotizaciones, pedidos, pagos, clientes, proveedores ni usuarios.
- Toda la carga es una transacción: si algo falla, no queda nada a medias. La simulación ejecuta lo mismo y revierte.
- Imágenes con identificador determinista (`barbaro/products/sof-001`, `barbaro/materials/tela-estandar-dove`):
  volver a ejecutar no duplica archivos.

## 1. Regenerar y validar los datos (opcional)

```bash
python -I scripts/extract-catalog.py "/ruta/CATÁLOGO BARBARO CON PRECIOS.pdf" data/catalog
python -I scripts/validate-catalog.py data/catalog
python -I scripts/pending-report.py data/catalog PENDIENTES_CATALOGO_BARBARO.md
```

Requiere Python 3.10+, `pymupdf` y `pillow`. La extracción es determinista.

## 2. Carga local (desarrollo)

```bash
./mvnw -q -DskipTests package
# Simulación (no escribe nada):
SPRING_PROFILES_ACTIVE=dev DB_PORT=5433 DB_NAME=barbaro_dev scripts/seed-catalog.sh simulate first
# Carga real local con fotografías al almacenamiento local:
SPRING_PROFILES_ACTIVE=dev DB_PORT=5433 DB_NAME=barbaro_dev scripts/seed-catalog.sh load first --images
```

Cada ejecución escribe un reporte en `data/catalog/reports/` (ignorado por Git) con altas, coincidencias,
conflictos y pendientes.

## 3. Carga en Render (PRODUCCIÓN) — sólo con autorización explícita de Barbaro

La base de Render no acepta conexiones externas (`ipAllowList: []`) y el plan gratuito no ofrece consola, por lo
que la carga se ejecuta **dentro del servicio `barbaroapi`**. La imagen Docker incluye `data/catalog` en
`/app/catalog`. El comando se activa con variables de entorno del servicio (Render → barbaroapi → Environment):

**Paso A — Respaldo.** Antes de escribir, genera un respaldo/exportación de la base desde el panel de Render
(Database → Backups/Exports, según lo que ofrezca el plan contratado). Si el plan no lo permite, documenta el estado
actual (número de productos, materiales y categorías) para comparar después.

**Paso B — Simulación.** Agrega estas variables y guarda (Render reinicia el servicio):

```
BARBARO_CATALOG_SEED_ENABLED=true
BARBARO_CATALOG_SEED_DIR=/app/catalog
BARBARO_CATALOG_SEED_DRY_RUN=true
BARBARO_CATALOG_SEED_BATCH=first
BARBARO_CATALOG_SEED_EXIT=false   (predeterminado; el servicio sigue atendiendo)
```

En *Logs* aparecerá «Resultado de la carga del catálogo» con el reporte completo (estado `DRY_RUN_ROLLED_BACK`).
Revisa altas, coincidencias y conflictos.

**Paso C — Carga real** (requiere también las variables `CLOUDINARY_*` ya configuradas en el servicio):

```
BARBARO_CATALOG_SEED_DRY_RUN=false
BARBARO_CATALOG_SEED_UPLOAD_IMAGES=true
BARBARO_CATALOG_SEED_CONFIRM=CARGAR-CATALOGO
```

Sin `BARBARO_CATALOG_SEED_CONFIRM=CARGAR-CATALOGO` la carga real se rechaza. Verifica en el log el estado `OK`.

**Paso D — Desactivar.** Elimina todas las variables `BARBARO_CATALOG_SEED_*`. Si quedaran activas, cada reinicio
volvería a ejecutar la carga; no duplicaría nada (es idempotente), pero no es necesario.

Para la siguiente tanda repite B–D con `BARBARO_CATALOG_SEED_BATCH=all`.

## Revertir una carga (manual, sólo si es necesario)

Los productos creados por la carga tienen registro en `catalog_product_sources`. Para retirarlos sin afectar datos
históricos, desactívalos desde el sistema (Productos → Desactivar). No se recomienda borrar registros que ya se hayan
usado en cotizaciones.

## Continuar alimentando el catálogo

1. Barbaro captura costos y unidades de materiales (Catálogo → Materiales).
2. En cada producto: Editar → materiales de fabricación y cantidades. La pestaña **Catálogo** muestra el precio
   publicado, el texto original y los materiales mencionados en la ficha.
3. Revisa `PENDIENTES_CATALOGO_BARBARO.md` y confirma los puntos marcados.
