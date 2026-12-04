# Seguimiento del desarrollo

Última actualización: 3 dic 2026.

## Segunda iteración (3 dic 2026)
- Productos identificados por código, con checklist de materiales (`product_materials`), tiempo de fabricación (valor, máximo y unidad) y medidas largo/ancho/alto/diámetro.
- Medidas personalizadas por regla de tres: método A (proporcional) o B (por componentes); costo de referencia de materiales **o** del proveedor, nunca ambos.
- Materiales con precio pendiente (nunca $0), 10 tipos, unidades PZA/ML/M2/JGO/SRV; una regla por material con base explícita.
- Cotizaciones con IVA por interruptor, sin flete manual, alta rápida de cliente (sólo WhatsApp), CONVERTIR EN PEDIDO idempotente → VER PEDIDO, opciones de PDF con vista previa.
- PDF de cotización y de pedido separados, con lista blanca de campos (nunca costos).
- Pagos: 2 indicadores, filtro por cliente, historial con acumulado, REGISTRAR ABONO, sin sobrepagos, correcciones sólo por anulación.
- Retirados: características/variantes e importación. Migración única nueva: V9.
- Evidencia: API 64 pruebas (incluye 20 del motor y casos de regla de tres); web: typecheck, lint, build y 18 pruebas E2E contra la API local con datos de demostración.

| Etapa | Estado | Evidencia |
|---|---|---|
| 1. Fundamentos (proyectos, PostgreSQL, Flyway, seguridad, login, usuarios/permisos, sistema visual, navegación) | ✅ | Migraciones V1–V8; `SecurityIntegrationTest`; E2E de autenticación |
| 2. Catálogo (categorías, productos, fotos, materiales, atributos, variantes, códigos) | ✅ | Pantallas y API; variantes bajo demanda; búsqueda por código |
| 3. Motor de precios (reglas, consumos, incrementos, márgenes, configurador, desglose) | ✅ | 36 pruebas unitarias; configurador con precio en vivo |
| 4. Operación comercial (clientes, proveedores, cotizaciones, PDF, historial, revisiones) | ✅ | `QuotationFlowIntegrationTest`; E2E flujo comercial |
| 5. Pedidos y pagos (conversión, estados, anticipos, abonos, liquidaciones, saldos, proveedores) | ✅ | `PaymentsIntegrationTest` (incl. concurrencia) |
| 6. Administración (dashboard, importaciones, configuración, auditoría) | ✅ | Pantallas conectadas a datos reales |
| 7. Producción (pruebas, Docker, Render, Vercel, documentación, builds) | ✅ con notas | Builds OK; Docker no disponible localmente; blueprint en plan gratuito |

## Pendientes técnicos / mejoras sugeridas
- Afinar el diseño del PDF con el documento de referencia original de Barbaro cuando esté disponible.
- Configurar Cloudinary y SMTP en Render.
- Migrar a planes de pago de Render antes de operar con datos reales (la base gratuita vence y no tiene respaldos).
- Pruebas de carga no realizadas (volumen esperado bajo).

## Repositorios
- API: https://github.com/godusoop28/barbaroapi
- Web: https://github.com/godusoop28/barbaroweb

## Carga inicial de datos reales del catálogo (3 dic 2026)

- Extracción determinista del «CATÁLOGO BARBARO CON PRECIOS.pdf» (175 páginas) con `scripts/extract-catalog.py`:
  236 productos/presentaciones, 196 precios publicados como referencia, 93 materiales, 162 fotografías de producto y
  80 muestras de material recortadas del PDF (verificadas visualmente).
- `scripts/validate-catalog.py`: 2,251 comprobaciones sin errores (incluye las tablas revisadas de sofás, módulos, sillones y bancas).
- Migración V10 (sólo crea tablas): `catalog_product_sources`, `catalog_price_references`, `catalog_product_materials`,
  `catalog_material_sources`, `catalog_seed_runs`. Los precios publicados nunca se usan como costo.
- Comando interno `CatalogSeedRunner` / `CatalogSeedService`: transaccional, idempotente, simulación por omisión,
  confirmación obligatoria para carga real; no modifica registros existentes. Endpoint de lectura
  `GET /api/v1/products/{id}/catalog-source`.
- Probado: 3 pruebas de integración (simulación, carga real + segunda ejecución, catálogo completo) y carga real sobre la
  base local de desarrollo. **No se ha ejecutado en Render ni se han subido imágenes a Cloudinary.**
- Instrucciones: `docs/CARGA_CATALOGO.md`. Pendientes: `PENDIENTES_CATALOGO_BARBARO.md`.

### Carga en Render — primera tanda (3 dic 2026)

- Autorizada por Barbaro. Respaldo previo con `pg_dump` (fuera del repositorio).
- Simulación y carga real ejecutadas sobre Render PostgreSQL **sin fotografías** (por indicación de Barbaro):
  98 productos, 93 materiales (precio pendiente), 106 referencias de precio (1 pendiente de confirmación),
  62 materiales mencionados, 98 fichas de origen; correo comercial hola@barbarointeriorismo.com; condición «Cuidados»
  agregada y «Condiciones de entrega» provisional reemplazada. Se conservaron las condiciones ya redactadas en producción.
- Verificado en la base: 0 costos/precios fijos, 0 composiciones inventadas, 0 cotizaciones/pedidos/clientes creados.
- Corrección: la búsqueda de condiciones reconoce títulos equivalentes («Fabricación y tiempo de entrega») para no duplicarlas.
- Pendiente: subir fotografías (Cloudinary) y la siguiente tanda.

## Precio del carpintero por mueble (4 dic 2026)

- Indicación de Barbaro: la madera la cotiza el carpintero por mueble, no por pieza ni por cantidad, y varía según el mueble.
- V11 (sólo agrega columnas): `material_types.cost_basis` (Madera y Carpintería = `PER_PRODUCT`) y
  `product_materials.cost_basis` / `product_cost`. La cantidad ya no es obligatoria para esos materiales.
- Motor: `PER_PRODUCT` usa el precio del carpintero tal cual (sin reglas por unidad); vacío = pendiente, nunca $0.
- Pruebas: 3 nuevas del motor (70 en total, todas pasan); E2E 18/18; revisado en pantalla (Editar → Materiales).
