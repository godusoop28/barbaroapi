# Manual de usuario — Sistema administrativo Barbaro

## Entrar al sistema
1. Abre la dirección del sistema y escribe tu correo y contraseña.
2. Si olvidaste tu contraseña, usa **¿Olvidaste tu contraseña?**: recibirás un enlace válido 30 minutos.
3. Cambia tu contraseña en **Mi perfil** (menú con tus iniciales, arriba a la derecha).

Sólo verás las secciones que tu rol permite.

## Inicio
Resumen del negocio: productos, cotizaciones pendientes, pedidos, saldos por cobrar y por pagar. Usa **Desde / Hasta** o los botones rápidos para cambiar el periodo. *Cotizado* no es lo mismo que *vendido*, y *vendido* no es lo mismo que *cobrado*.

## Catálogo
- **Categorías**: nombre y prefijo (ej. SOF). El prefijo se usa para los códigos nuevos.
- **Materiales**: maderas, telas, piel, mármol, etc. Si cambias un precio aquí, todas las cotizaciones **nuevas** lo usarán. Las ya emitidas no cambian.
  - En *Tipos y rangos* agrupa materiales por rango (ej. Tela → Estándar / Premium).
- **Características y variantes**: madera, tapicería, acabado… y sus opciones (Nogal, Premium…). El código de cada opción forma parte del código del mueble.
- **Reglas de precios**: indica cómo cambia el precio cada opción: porcentaje, monto fijo, por metro, sustitución de material o sin incremento.
- **Productos**: crea el modelo base y, en su detalle:
  1. *Fotografías* reales.
  2. *Tamaños* (2 plazas, Queen…), con su costo si varía.
  3. *Características* que aplican y opciones permitidas (⭐ = predeterminada).
  4. *Consumos*: cuánto material usa (ej. 11 m de tela) y si el costo base ya lo incluye.
  5. *Simular precio*: elige las opciones y verás el código, el precio y el desglose.
  Si aparece “Configuración pendiente”, completa lo que indica antes de cotizar.

## Cotizar
1. **Cotizaciones → Crear cotización** (o desde un producto con **Agregar a cotización**).
2. Elige o registra al cliente (el sistema avisa si parece duplicado).
3. Busca el mueble por **código** (ej. SOF-001-3P-NOG-PRE) o por nombre, ajusta la configuración y agrégalo. Repite para más productos.
4. Ajusta cantidades, descuentos (si tienes permiso), flete, embalaje, vigencia y observaciones.
5. **Guardar como borrador** → revisa la **Vista previa**.
6. **Emitir**: los precios y condiciones quedan fijos. Descarga el **PDF**.
7. Registra **Marcar enviada**, y después **Aceptada** o **Rechazada**.
8. ¿Hay que cambiar algo de una cotización emitida? Usa **Crear revisión**.
9. Una cotización aceptada se convierte en pedido con **Convertir en pedido** (sólo una vez).

## Pedidos
- La línea de avance muestra el estado de fabricación; los botones avanzan al siguiente estado.
- **Registrar cobro**: fecha, importe, método, referencia y comprobante. El sistema decide si es anticipo, abono o liquidación y no permite cobrar más que el saldo.
- **Proveedores**: asigna quién fabrica cada parte, el costo acordado y el anticipo; después **Pagar a proveedor**.
- ¿Un movimiento estuvo mal? **Anular** (con motivo). Nunca se borra; queda marcado.

## Anticipos y pagos
Cuentas por cobrar y por pagar de todos los pedidos, cobros y pagos del periodo. La diferencia entre cobros y pagos **no es la utilidad**.

## Clientes y proveedores
Busca por nombre, teléfono, correo o folio. En el detalle ves cotizaciones, pedidos, pagos y saldos. Los clientes con historial no se borran: se desactivan.

## Configuración (administradores)
- **Usuarios**: crear, cambiar roles, desbloquear o desactivar (cierra sus sesiones al instante).
- **Roles y permisos**: qué puede hacer cada rol (por ejemplo, ver costos).
- **Configuración general**: datos de la empresa, logotipo, IVA, anticipo, margen, folios y condiciones de venta.
- **Importación de datos**: descarga la plantilla, llénala, cárgala, revisa la vista previa y confirma. Puedes descargar un reporte de errores.
- **Bitácora**: quién hizo qué y cuándo.

## Consejos
- Si alguien más modificó la información mientras la editabas, el sistema te pedirá recargar.
- Si ves “Tu sesión expiró”, vuelve a iniciar sesión.
- El primer acceso del día puede tardar un poco si el servidor estaba en reposo (plan gratuito).
