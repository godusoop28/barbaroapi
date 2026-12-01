# Seguridad

## Autenticación

- Contraseñas con **BCrypt (factor 12)**; política: ≥ 10 caracteres con letras y números.
- **JWT de acceso** HS256 de 15 min con `issuer` y versión de token del usuario (`tv`). En cada solicitud la API recarga al usuario: si está inactivo o su versión cambió, el token deja de valer **de inmediato**.
- **Refresh token** opaco de 256 bits, guardado sólo como hash SHA-256, con rotación en cada uso y familia de tokens: reutilizar un token ya rotado revoca toda la familia (posible robo). Ventana de 20 s para refrescos simultáneos de dos pestañas.
- Bloqueo temporal de la cuenta tras 5 intentos fallidos (15 min) + límite de 20 intentos por IP cada 10 min. Respuesta idéntica para correo inexistente o contraseña incorrecta (con tiempo constante).
- Recuperación de contraseña con token de un solo uso, 30 min, hash en base de datos; respuesta idéntica exista o no el correo; los tokens no se registran en logs de producción.
- Desactivar un usuario, cambiar sus roles o su contraseña revoca sus sesiones.
- No existe registro público; sólo administradores crean usuarios. No se puede desactivar ni quitar permisos al último administrador.

## Capa BFF (Next.js)

- Cookies `bar_at` (HttpOnly, `/`), `bar_rt` (HttpOnly, `SameSite=Strict`, `path=/api/auth`), `Secure` en producción. Nada en `localStorage`.
- CSRF: doble envío (`bar_csrf` + `X-CSRF-Token`) y validación de `Origin` en toda mutación.
- El proxy sólo acepta recursos de una lista blanca y segmentos `[A-Za-z0-9._-]`; nunca construye URLs externas. `API_BASE_URL` no puede ser localhost en producción.
- `Cache-Control: no-store` en respuestas privadas; cabeceras `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`, `Permissions-Policy`.

## Autorización

- 35 permisos granulares (`DASHBOARD_VIEW`, `COSTS_VIEW`, `PAYMENTS_VOID`, …). Verificación con `@PreAuthorize` en cada endpoint **y** en la capa de servicios.
- Datos sensibles filtrados en el servidor: sin `COSTS_VIEW` la API no entrega costos, componentes, desglose interno ni costos de proveedores; sin `PROFITS_VIEW` no entrega utilidad; montos cobrados sólo con `CUSTOMER_PAYMENTS_VIEW`.
- El PDF comercial nunca incluye costos, proveedores, márgenes ni utilidades (verificado por prueba).

## Archivos

- Límite por tipo (imágenes 8 MB, comprobantes 10 MB), extensiones permitidas y **verificación de la firma real** del contenido (JPEG/PNG/WEBP/PDF); nombres saneados; claves UUID.
- Imágenes de catálogo públicas en Cloudinary; **comprobantes de pago privados** (`authenticated`), servidos sólo por la API a quien tenga permiso sobre el pago correspondiente.
- Limpieza diaria de archivos huérfanos; nunca se borran imágenes referenciadas por cotizaciones.

## Otros

- SQL parametrizado (JPA/JdbcTemplate); campos de orden en lista blanca; patrones `LIKE` escapados.
- React escapa toda salida; el texto con HTML se guarda como dato.
- Errores Problem Details sin trazas de pila; Actuator sólo `health`/`info` sin detalles; Swagger deshabilitado en producción.
- Bitácora de operaciones sensibles sin contraseñas, tokens ni secretos.
- Pruebas automatizadas: no autenticado, usuario desactivado, token inválido, rotación/reutilización de refresh, costos sin permiso, pagos sin permiso, descarga de comprobante ajeno, archivos maliciosos, inyección SQL, XSS, CSRF (E2E), CORS.
