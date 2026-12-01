# Pruebas

## Backend — `./mvnw test` → **75 pruebas, 0 fallas** (1 dic 2026)

| Suite | Cobertura |
|---|---|
| `PricingEngineTest` (36) | Caso ilustrativo $46,862.55; incremento vs. margen; margen ≥ 100 %; estrategia faltante; % sobre costo base y sobre componente; fijo; por metro según tamaño; unidad incorrecta; % sobre precio del material; sustitución con/sin estándar incluido; reemplazo de componente; sin incremento; regla faltante; atributo sin precio; estándar incluido; especificidad producto/tamaño/opción/rango; ambigüedad; acumulables; flete/embalaje incluidos, independientes y absorbidos; cantidades; descuentos inválidos; redondeo; precio fijo; precio especial |
| `QuotationCalculatorTest` (5) | Totales, descuento general sobre neto, flete sin IVA, límites de descuento, costos |
| `BalanceCalculatorTest` (5) | Escenario $50,000 (15k+10k+5k → saldo $20,000), proveedor $28,000 (8k+6k → saldo $14,000), estados financieros, tipos de movimiento |
| `QuotationFlowIntegrationTest` (11) | Cotización completa, varias partidas, PDF sin costos y con folio, PDF multipágina, **precios históricos intactos tras cambiar reglas**, actualizar precios de borrador, revisión, **conversión única concurrente**, transiciones inválidas, descuento máximo, permisos de descuento, configuración incompleta, ventas sin costos |
| `PaymentsIntegrationTest` (7) | Escenario del documento, anulación, liquidación, sobrepago, idempotencia, **concurrencia de cobros**, pagos a proveedor sin mezclar asignaciones ni pedidos, cancelación, ocultamiento de saldos |
| `SecurityIntegrationTest` (11) | No autenticado, contraseña incorrecta y bloqueo, permisos por endpoint, costos por rol, usuario desactivado, último administrador, rotación/reutilización de refresh, validación de archivos y descarga de comprobantes, inyección SQL, XSS, errores por campo, CORS, Actuator |

Integración contra **PostgreSQL real**: Testcontainers si hay Docker; si no, `TEST_DB_URL` (por defecto `jdbc:postgresql://localhost:5433/barbaro_test`). En este entorno se ejecutaron contra PostgreSQL 16 local (sin Docker disponible).

## Frontend

- `npm run typecheck` ✔ · `npm run lint` ✔ (sólo avisos por navegaciones completas intencionales tras login/logout) · `npm run build` ✔
- **Playwright** `npm run test:e2e` → **15 pruebas aprobadas** (1 omitida condicionalmente):
  - Redirección sin sesión, credenciales incorrectas, validación del login, tokens no accesibles desde JS ni en localStorage, proxy rechaza mutación sin CSRF, ventas sin acceso a configuración, cerrar sesión.
  - Productos: filtros, vista de tarjetas, configurador recalcula precio, ventas no recibe costos, validación de formulario.
  - **Flujo comercial completo**: búsqueda por código → configuración → cotización con 2 partidas → emitir → descargar `Cotizacion_BAR_XXXX.pdf` → enviada → aceptada → convertir en pedido → registrar anticipo → ver movimiento.
  - Responsive (Pixel 7): menú lateral móvil.

## Verificación manual realizada

- Revisión visual del dashboard, configurador y PDF (renderizado a imagen).
- API: login, filtrado de costos para Ventas (403/401 esperados), PDF descargable.

## No ejecutado en este entorno

- Construcción de la imagen Docker (Docker no está instalado). El `Dockerfile` es estándar multietapa; se valida al desplegar en Render.
- Envío real de correo y Cloudinary (faltan credenciales); cubiertos con almacenamiento local y registro del enlace en dev.
