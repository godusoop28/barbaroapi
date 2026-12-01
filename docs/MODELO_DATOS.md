# Modelo de datos

Migraciones Flyway en `barbaroapi/src/main/resources/db/migration` (V1 seguridad · V2 catálogo · V3 precios · V4 clientes/proveedores · V5 cotizaciones y folios · V6 pedidos y pagos · V7 configuración, auditoría e importaciones · V8 categorías iniciales). Las migraciones aplicadas no se modifican; los cambios futuros se agregan como V9, V10…

```mermaid
erDiagram
  users }o--o{ roles : user_roles
  roles ||--o{ role_permissions : tiene
  users ||--o{ refresh_tokens : sesiones
  categories ||--o{ products : agrupa
  products ||--o{ product_sizes : tamanos
  products ||--o{ product_components : desglose
  products ||--o{ product_images : fotos
  products ||--o{ product_attributes : caracteristicas
  product_attributes }o--o{ attribute_options : product_attribute_options
  attributes ||--o{ attribute_options : opciones
  attribute_options }o--o| materials : material
  attribute_options }o--o| material_grades : rango
  material_types ||--o{ material_grades : rangos
  material_types ||--o{ materials : materiales
  products ||--o{ product_material_consumptions : consumos
  products ||--o{ variant_constraints : restricciones
  products ||--o{ product_variants : variantes
  product_variants ||--o{ variant_option_values : opciones
  pricing_rules }o--o| attribute_options : objetivo
  pricing_rules }o--o| materials : objetivo
  pricing_rules }o--o| material_grades : objetivo
  products ||--o{ product_pricing_overrides : precios_especiales
  suppliers }o--o{ products : supplier_products
  suppliers }o--o{ materials : supplier_materials
  customers ||--o{ quotations : cotiza
  quotations ||--o{ quotation_items : partidas
  quotation_items ||--o{ quotation_item_options : snapshot_opciones
  quotations ||--o| orders : convierte
  orders ||--o{ order_items : partidas
  orders ||--o{ order_suppliers : asigna
  order_suppliers }o--|| suppliers : proveedor
  orders ||--o{ customer_payments : cobros
  order_suppliers ||--o{ supplier_payments : pagos
  stored_files ||--o{ customer_payments : comprobante
```

## Decisiones

- **Llaves primarias `bigserial`** internas; los códigos comerciales (`products.base_code`, `product_variants.config_code`, folios) son `UNIQUE` pero nunca llave primaria.
- **Variantes bajo demanda**: `product_variants` sólo guarda configuraciones usadas; `config_key` normalizada (`s{tamaño}|{atributo}={opción}…` ordenada) evita duplicados; inserción con `ON CONFLICT DO NOTHING` para concurrencia.
- **Snapshots**: `quotation_items`/`quotation_item_options`/`order_items` copian nombre, código, opciones, medidas, imagen, precio y costo.
- **Rangos comerciales** (`material_grades`) permiten que varios materiales compartan una regla.
- **Tamaños** como entidad propia (no una característica más) porque determinan costo base, medidas y consumos.
- **Pagos** nunca se eliminan (`status VALID/VOIDED` con motivo, usuario y fecha); `idempotency_key UNIQUE`.
- **Saldos** (`orders.total_paid/balance`, `order_suppliers.total_paid/balance`) se recalculan desde los movimientos válidos dentro de la misma transacción, con la fila bloqueada (`SELECT … FOR UPDATE`). `CHECK total_paid <= agreed_cost` como red de seguridad.
- **Conversión única**: `UNIQUE (orders.quotation_id)` + bloqueo de la cotización.
- **Folios** con `UPDATE document_sequences … RETURNING` (sin duplicados concurrentes).
- **Bloqueo optimista** (`version`) en entidades editables; el frontend envía la versión y recibe 409 “otra persona modificó…”.
- **CHECK** de importes no negativos, márgenes < 100 %, estados válidos, coherencia objetivo/regla; índices en búsquedas frecuentes (nombre, código, cliente, estado, fechas).
- Timestamps `timestamptz` en UTC; fechas de negocio (`date`) en zona America/Mexico_City.
- Imágenes fuera de la base (sólo metadatos en `stored_files`).
