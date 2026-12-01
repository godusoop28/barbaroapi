# Requerimientos — Fase 1 (sistema administrativo interno)

Origen: reunión con Mafer Ponce y Andy (30-nov-2026) y documento de especificaciones.

## Problema
Muchas variaciones por modelo (tamaño, madera, tela, piel, acabados, herrería, piedra…) y cálculos manuales en Excel difíciles de mantener.

## Requerimientos y cómo se atienden

| Requerimiento | Solución |
|---|---|
| Sistema en Internet compartido; cambios visibles para todos | Web (Vercel) + API (Render) + PostgreSQL |
| Fácil de usar (soluciones en Excel previas no funcionaron) | Interfaz en español sencillo, configurador visual, flujos guiados, mensajes claros |
| Administrar muebles, precios, características y usuarios sin el desarrollador | Catálogo, reglas, características, usuarios y roles configurables |
| Cambios de madera por porcentaje | Reglas porcentuales sobre costo base o componente madera |
| Cambios de tela por rango y metros | Rangos comerciales + consumo por tamaño + regla por metro / % sobre precio por metro / sustitución |
| Buscar mueble por código y agregarlo a una cotización | Búsqueda que interpreta códigos completos (`SOF-001-3P-NOG-PRE`) |
| Seguimiento de anticipos de clientes y proveedores por pedido | Cobros, pagos, saldos, centro de anticipos y pagos |

## Alcance incluido
Autenticación, usuarios, roles/permisos, dashboard, categorías, productos, materiales, características, variantes, códigos, motor de precios, clientes, proveedores, cotizaciones, PDF, pedidos, anticipos/liquidaciones (clientes y proveedores), saldos, importación Excel, configuración, seguridad y bitácora.

## Fuera de alcance (fase 1)
Tienda en línea, catálogo/portal público, carrito, pasarelas de pago, portal de proveedores, imágenes con IA, 3D, CFDI, contabilidad, conciliación bancaria, inventario avanzado, planeación de producción, paqueterías. No se muestran módulos deshabilitados de estas funciones.

Ver [PENDIENTES_CLIENTE.md](PENDIENTES_CLIENTE.md) para la información que debe proporcionar BÁRBARO.
