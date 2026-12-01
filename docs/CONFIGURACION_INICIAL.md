# Configuración inicial y entorno local

## Requisitos

- Java 21+ (JDK), Node.js 20.9+ (probado con 24), PostgreSQL 16 (o Docker).

## Pasos locales

```bash
# 1. Base de datos y correo de prueba
docker compose up -d                # PostgreSQL :5432, Mailpit :8025
# 2. API
cd barbaroapi && cp .env.example .env
./mvnw spring-boot:run              # http://localhost:8080 · Swagger: /swagger-ui.html
# 3. Frontend
cd ../barbarofront && cp .env.example .env.local && npm install && npm run dev   # http://localhost:3000
```

- Flyway ejecuta las migraciones al arrancar la API.
- Perfil `dev` = datos ficticios de demostración: `admin@barbaro.local`, `ventas@`, `operaciones@`, `finanzas@` · contraseña de desarrollo `Barbaro2026` (sólo dev).
- Para empezar sin datos demo: `DEMO_DATA=false` y `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD`.
- Sin Docker: usar un PostgreSQL local y ajustar `DB_HOST/DB_PORT/DB_NAME/DB_USERNAME/DB_PASSWORD`.

## Pruebas y builds

```bash
cd barbaroapi && ./mvnw test           # unitarias + integración (Testcontainers o TEST_DB_URL)
./mvnw package                         # target/barbaroapi.jar
cd ../barbarofront && npm run typecheck && npm run lint && npm run build
npm run test:e2e                       # requiere API (perfil dev) en :8080
```

## Primer uso en producción (orden recomendado)

1. Iniciar sesión con el administrador inicial y cambiar la contraseña.
2. **Configuración general → Empresa**: nombre, contacto, logotipo oficial.
3. **Configuración → Comercial**: IVA, % de anticipo, vigencia, descuento máximo y **estrategia de ganancia** (requerida para cotizar productos “a partir del costo”).
4. **Configuración → Documentos**: prefijos de folio y condiciones comerciales definitivas.
5. **Usuarios y roles**: crear al equipo y ajustar permisos.
6. **Catálogo**: categorías (ya cargadas) → materiales y rangos → características y opciones → reglas de precios → productos (fotos, tamaños, características, consumos). También puede usarse **Importación de datos**.
7. Simular precios en cada producto antes de cotizar.
