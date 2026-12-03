# Arquitectura

```mermaid
flowchart LR
  U[Navegador<br/>equipo Barbaro] -- HTTPS mismo origen --> V[barbaroweb<br/>Next.js 16 en Vercel]
  V -- Route Handlers BFF<br/>Bearer JWT --> A[barbaroapi<br/>Spring Boot 3.5 en Render]
  A -- JDBC red interna --> D[(PostgreSQL 16<br/>Render barbarodb)]
  A -- API firmada --> C[(Cloudinary<br/>imágenes públicas / comprobantes autenticados)]
  A -- SMTP --> M[Proveedor de correo]
```

## Principios

- **Separación total**: el frontend sólo presenta y valida formularios; todas las reglas críticas (precios, saldos, permisos, transiciones de estado) viven en la API.
- **Monolito modular** en Spring Boot (sin microservicios, colas ni caches externos): adecuado para ~4–20 usuarios.
- **PostgreSQL** como única fuente de verdad; esquema versionado con Flyway; Hibernate en `validate`.
- **Mismo origen**: el navegador nunca llama a la API directamente. Los tokens viven en cookies HttpOnly del dominio del frontend.

## Backend (`com.barbaro.api`)

| Paquete | Responsabilidad |
|---|---|
| `auth`, `security` | Login, JWT de acceso (15 min), refresh rotativo con detección de reutilización, recuperación de contraseña, filtro JWT que recarga usuario/permisos en cada solicitud |
| `users` | Usuarios, roles, permisos; protección del último administrador; inicialización segura del primer administrador |
| `categories`, `materials`, `attributes` | Catálogos administrables |
| `products` | Producto base, tamaños, componentes de costo, consumos, restricciones, fotografías, variantes bajo demanda, búsqueda por código |
| `pricing` | `PricingEngine` (función pura), `ConfigurationLoader` (carga y valida), reglas, precios especiales |
| `customers`, `suppliers` | CRM sencillo y proveedores |
| `quotations` | Cotizaciones con snapshots, revisiones, estados, PDF (PDFBox) |
| `orders`, `payments` | Pedidos, asignación de proveedores, cobros/pagos con bloqueo de fila e idempotencia |
| `dashboard`, `imports`, `settings`, `files`, `audit` | Indicadores, Excel (POI), configuración y folios, archivos, bitácora |
| `common`, `config` | Errores Problem Details, paginación, dinero, conversión de `DATABASE_URL` |

Cada módulo separa controlador (HTTP + `@PreAuthorize`), servicio (reglas + verificación de permisos de datos), repositorio y DTO. Las entidades usan llaves foráneas como identificadores (sin relaciones bidireccionales) y los DTO se arman con consultas por lotes para evitar N+1.

## Frontend (`src/`)

`app/` rutas (App Router) · `app/api/*` capa BFF · `components/ui` sistema de componentes · `components/catalog|commercial` componentes de dominio (`VariantConfigurator`, `PriceBreakdown`, `QuotationEditor`, `PaymentForm`…) · `providers` sesión y React Query · `lib` cliente HTTP, formatos es-MX, etiquetas · `types` tipos de dominio + `openapi.ts` generado.

## Flujos

```mermaid
sequenceDiagram
  participant N as Navegador
  participant B as Next.js (BFF)
  participant A as API
  N->>B: POST /api/auth/login
  B->>A: POST /api/v1/auth/login
  A-->>B: access + refresh + usuario
  B-->>N: Set-Cookie bar_at, bar_rt (HttpOnly), bar_csrf
  N->>B: PATCH /api/proxy/products/1 (X-CSRF-Token)
  B->>B: valida Origin + CSRF + lista blanca
  B->>A: PATCH /api/v1/products/1 (Bearer)
  A-->>N: 200 (vía B, Cache-Control: no-store)
  Note over N,B: Ante 401 el cliente llama /api/auth/refresh una vez
```

Ver también: [MOTOR_PRECIOS.md](MOTOR_PRECIOS.md), [SEGURIDAD.md](SEGURIDAD.md), [MODELO_DATOS.md](MODELO_DATOS.md).
