# API REST (`/api/v1`)

Documentación interactiva: `/swagger-ui.html` · especificación: `/v3/api-docs` (en producción sólo con `SWAGGER_ENABLED=true`).

**Convenciones**: JSON; paginación `?page=0&size=20&sort=campo,asc|desc` (respuesta `{content,page,size,totalElements,totalPages}`); fechas ISO; importes como números decimales; bloqueo optimista con `version` (409 `CONCURRENT_MODIFICATION`).

**Errores** (Problem Details): `{ status, title, detail, code, errors?: [{field, message}] }`. Códigos usados: 400 validación, 401 sesión, 403 permiso, 404, 409 conflicto/duplicado, 413 archivo, 422 regla de negocio (`code` específico: `PRICING_INCOMPLETE`, `INVALID_TRANSITION`, `LAST_ADMIN`, `RULE_CONFLICT`, …), 429 intentos, 503 almacenamiento no configurado.

| Familia | Endpoints |
|---|---|
| Autenticación | `POST /auth/login` · `/refresh` · `/logout` · `/forgot-password` · `/reset-password` · `/change-password` · `GET/PATCH /auth/me` |
| Usuarios y roles | `GET/POST /users` · `GET/PATCH /users/{id}` · `PATCH /users/{id}/status` · `GET/POST /roles` · `GET/PATCH /roles/{id}` · `GET /permissions` |
| Categorías | `GET/POST /categories` · `GET/PATCH/DELETE /categories/{id}` · `PATCH /categories/{id}/status` · `POST /categories/reorder` |
| Productos | `GET/POST /products` · `GET /products/lookup?code=` · `GET /products/next-code` · `GET/PATCH /products/{id}` · `POST /products/{id}/duplicate` · `PATCH /products/{id}/status` · `GET /products/{id}/attributes` (configurador) · `GET /products/{id}/variants` · `PUT /products/{id}/sizes|components|attributes|consumptions|constraints|suppliers` · `POST /products/{id}/images` · `PATCH/DELETE /products/{id}/images/{imageId}` · `GET/POST /products/{id}/pricing-overrides` · `DELETE …/{overrideId}` |
| Materiales | `GET/POST /material-types` · `PATCH /material-types/{id}` · `POST /material-types/{id}/grades` · `PATCH /material-grades/{id}` · `GET/POST /materials` · `GET/PATCH /materials/{id}` · `PATCH /materials/{id}/status` |
| Características | `GET/POST /attributes` · `GET/PATCH /attributes/{id}` · `GET/POST /attributes/{id}/options` · `PATCH /attribute-options/{id}` |
| Precios | `POST /pricing/calculate` · `POST /pricing/validate-configuration` · `GET/POST /pricing/rules` · `GET/PATCH /pricing/rules/{id}` |
| Clientes | `GET/POST /customers` · `GET /customers/duplicates` · `GET/PATCH/DELETE /customers/{id}` · `PATCH …/status` · `GET …/{id}/quotations|orders|payments|balance` |
| Proveedores | `GET/POST /suppliers` · `GET/PATCH /suppliers/{id}` · `PATCH …/status` · `GET …/{id}/products|orders|payments|balance` · `GET/PUT …/{id}/materials` |
| Cotizaciones | `GET/POST /quotations` · `GET/PATCH /quotations/{id}` · `POST …/{id}/duplicate|issue|revision|status|refresh-prices|convert-to-order` · `GET …/{id}/pdf` |
| Pedidos | `GET /orders` · `GET/PATCH /orders/{id}` · `POST /orders/{id}/status` · `GET/POST /orders/{id}/suppliers` · `PATCH …/suppliers/{assignmentId}` · `GET/POST /orders/{id}/customer-payments|supplier-payments` (cabecera `Idempotency-Key`) |
| Pagos | `GET /payments/receivables|payables|summary|customers|suppliers` · `POST /payments/customers/{id}/void` · `POST /payments/suppliers/{id}/void` |
| Dashboard | `GET /dashboard/summary|charts|activity` |
| Importación | `GET /imports/templates/{type}` · `POST /imports/preview` · `POST /imports/confirm` · `GET /imports` · `GET /imports/{id}` · `GET /imports/{id}/errors` · `GET /imports/{id}/errors/report` |
| Configuración | `GET/PATCH /settings/company|commercial|document-templates` · `GET/POST /settings/units` |
| Archivos y auditoría | `POST /files/upload?purpose=` · `GET /files/{id}` · `GET /files/{id}/content` · `GET /audit` |

Tipos TypeScript: `barbarofront/src/types/openapi.ts` (generado con `npm run gen:api`) y `src/types/api.ts`.
