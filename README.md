# barbaroapi — API del sistema administrativo de BÁRBARO Interiorismo

API REST independiente (Java 21 · Spring Boot 3.5 · Spring Security + JWT · JPA/Hibernate · Flyway · PostgreSQL · PDFBox · Apache POI · Cloudinary).
Todas las rutas están bajo `/api/v1`. Documentación OpenAPI en `/swagger-ui.html` (habilitada en desarrollo; en producción sólo con `SWAGGER_ENABLED=true`).

## Módulos

`auth` · `users`/roles (RBAC granular) · `categories` · `materials` (tipos, rangos comerciales, materiales) · `attributes` (características y opciones) ·
`products` (tamaños, componentes de costo, consumos, restricciones, variantes bajo demanda, fotografías) · `pricing` (motor de costos y precios configurable) ·
`customers` · `suppliers` · `quotations` (snapshots históricos, revisiones, PDF) · `orders` · `payments` (anticipos, abonos, liquidaciones, anulaciones) ·
`dashboard` · `imports` (Excel) · `settings` · `files` · `audit`.

## Requisitos

- JDK 21 o superior (el código compila con `--release 21`).
- PostgreSQL 16 (con Docker: `docker compose up -d` desde la raíz del proyecto completo, o una instalación local).
- No necesitas Maven instalado: usa el wrapper `./mvnw` (`mvnw.cmd` en Windows).

## Desarrollo local

```bash
cp .env.example .env          # ajusta DB_* si es necesario
./mvnw spring-boot:run        # perfil dev por defecto → http://localhost:8080
```

- Flyway crea el esquema automáticamente (`src/main/resources/db/migration`).
- El perfil **dev** carga datos ficticios de demostración (`DEMO_DATA=true`): `admin@barbaro.local`, `ventas@`, `operaciones@`, `finanzas@` con contraseña de desarrollo `Barbaro2026`. Los precios y porcentajes son ilustrativos, **no** oficiales.
- Recuperación de contraseña en dev: el enlace se escribe en el log (y se envía a Mailpit si `MAIL_ENABLED=true`).

## Pruebas

```bash
./mvnw test
```

- Pruebas unitarias del motor de precios (incluye el caso ilustrativo: total **$46,862.55**), totales de cotización y saldos.
- Pruebas de integración contra PostgreSQL real: usan **Testcontainers** si hay Docker; si no, la base `TEST_DB_URL` (por defecto `jdbc:postgresql://localhost:5433/barbaro_test`, se limpia en cada prueba).
- Cubren: cotizaciones y PDF, conservación de precios históricos, revisiones, conversión única (también concurrente), cobros/pagos del documento ($50,000 / $28,000), sobrepagos, idempotencia, concurrencia, permisos, sesiones, archivos, inyección SQL, XSS, CORS.

## Producción (Render)

- `Dockerfile` multietapa (JRE 21, usuario no root) y `render.yaml` (Web Service `barbaroapi` + PostgreSQL `barbarodb` en la misma región, conexión interna).
- Variables: ver `.env.example`. `JWT_SECRET` es obligatorio (≥ 32 bytes). Almacenamiento: Cloudinary (obligatorio en prod).
- Primer administrador: define `BOOTSTRAP_ADMIN_EMAIL` y `BOOTSTRAP_ADMIN_PASSWORD` sólo para el primer arranque (si no hay usuarios) y elimínalas después.
- Health check: `/actuator/health`. Hibernate en `validate`; nunca se borran datos en despliegues.
- También acepta `DATABASE_URL` estilo `postgres://…` (se convierte a JDBC de forma segura).
