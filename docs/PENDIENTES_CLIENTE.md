# Información pendiente de Barbaro

El sistema es configurable: estos datos se capturan desde la interfaz (o por importación Excel) sin cambios de código. **No se habilitó ningún cálculo comercial con valores inventados**: en producción la estrategia de ganancia inicia vacía y los textos de condiciones están marcados “pendiente de validar”.

| # | Información | Dónde se captura | Estado |
|---|---|---|---|
| 1 | Catálogo completo de muebles | Productos / Importación | Pendiente |
| 2 | Fotografías reales | Producto → Fotografías | Pendiente |
| 3 | Códigos actuales de Barbaro | Producto → Código base / Importación | Pendiente (se conservan tal cual) |
| 4 | Medidas por modelo y tamaño | Producto → Medidas / Tamaños | Pendiente |
| 5 | Tipos de madera definitivos | Materiales / Características | Pendiente |
| 6 | Incrementos por madera (y si aplican al costo total o a la madera) | Reglas de precios (+ desglose de costos) | Pendiente |
| 7 | Clasificación de telas por rango | Materiales → Tipos y rangos | Pendiente |
| 8 | Precios por metro de telas | Materiales | Pendiente |
| 9 | Consumo de materiales por modelo/tamaño | Producto → Consumos | Pendiente |
| 10 | Costos de fabricación | Producto / Tamaños | Pendiente |
| 11 | Fórmulas comerciales particulares | Reglas de precios / Precios especiales | Pendiente |
| 12 | Margen o incremento (y %) | Configuración → Comercial | **Requerido para cotizar** |
| 13 | Reglas de embalaje | Producto (costo y modalidad) | Pendiente |
| 14 | Reglas de flete | Producto / cotización | Pendiente |
| 15 | Política de descuentos y máximo | Configuración → Comercial | Inicial 10 % |
| 16 | Condiciones de venta definitivas (entrega, garantía, madera, cambios, anticipo, liquidación, entrega) | Configuración → Documentos | Textos iniciales pendientes de validar |
| 17 | Política de IVA (¿siempre 16 %? ¿flete gravado?) | Configuración → Comercial | Inicial 16 %, flete gravado |
| 18 | Porcentaje real de anticipo | Configuración → Comercial | Inicial 60 % (del documento de referencia) |
| 19 | Condiciones de pago a proveedores | Proveedores / asignación en pedido | Pendiente |
| 20 | Estados operativos definitivos de pedidos | (requiere ajuste de código si cambian) | Propuestos |
| 21 | Permisos por empleado | Roles y permisos | Roles de ejemplo |
| 22 | Archivos Excel existentes para importar | Importación de datos | Pendiente (pueden requerir limpieza previa) |
| 23 | Logotipo oficial (PNG/JPG) | Configuración → Empresa | Pendiente |
| 24 | Documento PDF de referencia para afinar el diseño | — | El PDF actual sigue la estética descrita; afinar al recibir la referencia |
| 25 | Credenciales de Cloudinary y SMTP | Variables de entorno en Render | Pendiente |
| 26 | Correo del administrador definitivo | Usuarios | Pendiente |

## Tercera iteración: producto base personalizable (diciembre de 2026)

Datos que la clienta debe confirmar o capturar. El sistema no los inventa: mientras falten, la partida queda bloqueada o el dato se reporta.

| # | Información | Dónde se captura | Estado |
|---|---|---|---|
| 27 | Importe de carpintería y tapicería de cada mueble que no lo tenga | Producto → Mano de obra fija | Pendiente donde aparece «Importe pendiente» |
| 28 | Precio de maderas por mueble (lo da el carpintero) | Producto → Opciones → Madera | Pendiente; no se inventan precios |
| 29 | Clasificación de las 8 telas Sunbrella (¿estándar o premium?) | Materiales | Excluidas de la tarifa $500 / $1,000 hasta confirmar |
| 30 | Variedades y precios de cantera | Materiales (tipo «Cantera» ya creado) | Pendiente |
| 31 | Precios de herrería | Materiales | Pendiente |
| 32 | Precio de pieles | Materiales | Sin cambios: no se tocaron |
| 33 | Proveedores Miguel (tapicería) y Félix (flete) | Proveedores → Servicio | Asignar si no se reconocieron automáticamente (ver *Revisión del catálogo*) |
| 34 | Consolidación de códigos duplicados (un código por mueble base) | Productos → reporte en *Materiales → Revisión del catálogo* | Revisar uno por uno; el sistema no elimina nada |
| 35 | Precio base de productos en modalidad «Precio base + ajustes» o «Precio fijo» | Producto → Precio, flete y emplaye | Por producto, según decida la clienta |
| 36 | Productos cuyo flete o emplaye pueda ajustarse al cotizar | Producto → Precio, flete y emplaye | Por defecto no ajustable |
