# Seguimiento del desarrollo

Última actualización: 1 dic 2026.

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
- Afinar el diseño del PDF con el documento de referencia original de BÁRBARO cuando esté disponible.
- Configurar Cloudinary y SMTP en Render.
- Migrar a planes de pago de Render antes de operar con datos reales (la base gratuita vence y no tiene respaldos).
- Pruebas de carga no realizadas (volumen esperado bajo).

## Repositorios
- API: https://github.com/godusoop28/barbaroapi
- Web: https://github.com/godusoop28/barbaroweb
