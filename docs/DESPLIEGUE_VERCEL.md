# Despliegue del frontend en Vercel

Repositorio: `github.com/godusoop28/barbaroweb`.

1. Vercel → **Add New → Project** → importar `barbaroweb`. Framework: Next.js (detección automática; sin cambios de build).
2. Variables de entorno (Production y Preview):

| Variable | Valor | Notas |
|---|---|---|
| `API_BASE_URL` | `https://barbaroapi.onrender.com` (o el dominio asignado) | **Privada** (sin `NEXT_PUBLIC_`); nunca localhost |
| `NEXT_PUBLIC_APP_NAME` | `BÁRBARO Interiorismo` | |
| `NEXT_PUBLIC_APP_URL` | `https://<proyecto>.vercel.app` | |

3. Desplegar. Después, en Render, poner esa URL en `FRONTEND_URL` y `ALLOWED_ORIGINS` de `barbaroapi`.
4. Verificar: abrir `/login`, iniciar sesión, navegar a Productos y Cotizaciones.

Notas:
- Todas las operaciones pasan por `/api/proxy/*` y `/api/auth/*` (Route Handlers en el mismo dominio). Las cookies son `Secure` en producción.
- Si la API (plan gratuito) está suspendida, la primera solicitud puede tardar ~1 min; la interfaz muestra el error de conexión y permite reintentar.
- Dominio propio: agregarlo en Vercel y actualizar `NEXT_PUBLIC_APP_URL`, `FRONTEND_URL` y `ALLOWED_ORIGINS`.

## Acceso directo temporal (sin usuario y contraseña)

Si se definen en Vercel las variables **privadas** `QUICK_ACCESS_EMAIL` y `QUICK_ACCESS_PASSWORD` (credenciales de un usuario existente en la API), la pantalla `/login` muestra sólo el botón **Entrar al sistema** y el servidor de Next inicia sesión con ese usuario. Las credenciales nunca llegan al navegador y la API sigue validando permisos.

Alternativa sin contraseñas: en Render (`barbaroapi`) definir `QUICK_ACCESS_ENABLED=true`. La API inicia sesión directamente con `QUICK_ACCESS_EMAIL` (por defecto, `BOOTSTRAP_ADMIN_EMAIL`) y `/login` muestra el botón **Entrar como administrador**. Para desactivarlo: `QUICK_ACCESS_ENABLED=false`.

⚠️ Mientras esté activo, **cualquiera con la URL entra** con los permisos de ese usuario. Úsalo sólo para revisión/demostración y elimina ambas variables (y redespliega) antes de cargar información real.
