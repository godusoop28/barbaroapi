# Despliegue de la API en Render

Repositorio: `github.com/godusoop28/barbaroapi` (contiene `Dockerfile` y `render.yaml`).

## Recursos

| Recurso | Nombre | Plan configurado |
|---|---|---|
| PostgreSQL 16 | `barbarodb` (base `barbaro`, usuario `barbaro`) | **free** |
| Web Service (Docker) | `barbaroapi` | **free** |

Ambos en la **misma región** para usar la conexión interna.

### Limitaciones del plan gratuito (revisar precios vigentes en render.com/pricing)

- El Web Service gratuito se **suspende tras ~15 min sin tráfico**; la primera solicitud posterior tarda ~1 minuto en despertar.
- La base de datos gratuita tiene **vencimiento** (Render la elimina tras su periodo gratuito si no se cambia a un plan de pago) y no incluye respaldos. **Antes de cargar información real, cambiar a un plan de pago** (p. ej. Web Service *Starter* y PostgreSQL *Basic*) o hacer respaldos manuales periódicos.
- No hay disco persistente: los archivos van a Cloudinary.

## Variables de entorno

| Variable | Valor |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` | De `barbarodb` (conexión **interna**) |
| `DB_POOL_SIZE` | `4` (plan gratuito) |
| `JWT_SECRET` | Generado por Render (≥ 32 bytes) |
| `JWT_ACCESS_EXPIRATION` / `JWT_REFRESH_EXPIRATION` | `PT15M` / `P7D` |
| `FRONTEND_URL` | URL de Vercel (enlaces de recuperación) |
| `ALLOWED_ORIGINS` | URL de Vercel |
| `APP_TIMEZONE` | `America/Mexico_City` |
| `STORAGE_PROVIDER` | `cloudinary` |
| `CLOUDINARY_CLOUD_NAME` / `_API_KEY` / `_API_SECRET` | Panel de Cloudinary (mientras falten, la API funciona pero no permite subir archivos) |
| `MAIL_ENABLED`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_AUTH`, `MAIL_STARTTLS` | Proveedor SMTP (Brevo, SendGrid, Gmail Workspace…). Sin ellos la recuperación por correo no envía mensajes |
| `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD` | Sólo para el primer arranque; **eliminar después** |

Alternativa a `DB_*`: `DATABASE_URL` (`postgres://…`), convertida a JDBC por `DatabaseUrlEnvironmentPostProcessor`.

## Pasos

1. Render → **New → Blueprint** → seleccionar el repositorio `barbaroapi` (o crear manualmente: PostgreSQL `barbarodb` y Web Service Docker `barbaroapi` con health check `/actuator/health`).
2. Completar las variables marcadas como manuales.
3. Desplegar. Flyway crea el esquema y las 16 categorías; Hibernate valida (`ddl-auto=validate`).
4. Verificar `https://<servicio>.onrender.com/actuator/health` → `{"status":"UP"}`.
5. Entrar con el administrador inicial, **cambiar la contraseña**, corregir su correo en Usuarios y eliminar `BOOTSTRAP_ADMIN_*`.

## Respaldo y restauración

```bash
# Respaldo (usar la "External Database URL" del panel de Render)
pg_dump --no-owner --format=custom "$EXTERNAL_DATABASE_URL" -f barbaro_$(date +%F).dump
# Restauración en una base vacía
pg_restore --no-owner --clean --if-exists -d "$DESTINO_DATABASE_URL" barbaro_AAAA-MM-DD.dump
```

Se recomienda un respaldo semanal (o diario con plan de pago, que incluye respaldos automáticos). Nunca ejecutar `flyway clean` en producción (está deshabilitado).

## Despliegue de la V14 (producto base personalizable)

1. **Antes del push:** sacar un respaldo de la base de producción (ver «Respaldo y restauración»). La V14 cambia precios de telas.
2. **Push a `main`:** Render compila y, al arrancar, Flyway aplica las migraciones pendientes (V12, V13 si aún no estaban, y V14), cada una en su transacción. Si falla, no queda nada a medias.
3. **Verificar en la aplicación** (*Materiales → Revisión del catálogo*):
   - Conteo de telas en $500 y $1,000.
   - Pendientes y notas de la migración.
4. **Verificar por SQL** (opcional):
   ```sql
   SELECT source, count(*) FROM material_price_changes GROUP BY source;
   SELECT entity_type, count(*) FROM migration_notes WHERE migration = 'V14' GROUP BY entity_type;
   ```
5. **Frontend:** desplegarlo en Vercel después de la API. El configurador usa `/pricing/configurator/{id}`, que sólo existe desde la V14.
