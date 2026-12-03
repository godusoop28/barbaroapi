-- =====================================================================
-- V9: Segunda iteración (reunión del 3 de diciembre de 2026)
--   * Composición de materiales por producto (checklist) y costo automático.
--   * Tipos de material iniciales, precios pendientes, unidades.
--   * Reglas de precio asociadas directamente a materiales.
--   * Tiempo de fabricación en días/semanas/meses.
--   * Medidas personalizadas (regla de tres) y su snapshot histórico.
--   * IVA mediante interruptor, configuración de PDF, cotización → pedido.
--   * Contacto de clientes sólo por WhatsApp.
-- NO se eliminan tablas ni columnas: los datos históricos se conservan.
-- Las transformaciones ambiguas se registran en migration_notes.
-- =====================================================================

create table migration_notes (
    id          bigserial primary key,
    migration   varchar(20)   not null,
    entity_type varchar(40)   not null,
    entity_id   bigint,
    note        varchar(1000) not null,
    created_at  timestamptz   not null default now()
);

-- ---------------------------------------------------------------------
-- Nombre de la empresa (sin acento)
-- ---------------------------------------------------------------------
alter table company_settings alter column trade_name set default 'Barbaro Interiorismo';
update company_settings set trade_name = 'Barbaro Interiorismo' where trade_name in ('BÁRBARO Interiorismo', 'Bárbaro Interiorismo');

-- ---------------------------------------------------------------------
-- Unidades de medida: se retiran kilogramo y metro cúbico; se agrega servicio
-- ---------------------------------------------------------------------
update measurement_units set active = false where code in ('KG', 'M3');
insert into measurement_units (code, name, symbol, sort_order)
values ('SRV', 'Servicio', 'serv', 8)
on conflict (code) do nothing;

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V9', 'MATERIAL', m.id, 'El material «' || m.name || '» usa la unidad retirada ' || m.unit_code || '. Asigna una unidad vigente al editarlo.'
from materials m where m.unit_code in ('KG', 'M3');

-- ---------------------------------------------------------------------
-- Tipos de material iniciales (administrables desde la base de datos)
-- ---------------------------------------------------------------------
insert into material_types (name, code, default_unit, sort_order)
select v.name,
       case when exists (select 1 from material_types t where t.code = v.code) then left(v.code, 8) || 'N' else v.code end,
       v.unit, v.ord
from (values
    ('Madera',        'MAD',  'PZA', 1),
    ('Tela estándar', 'TELS', 'ML',  2),
    ('Tela premium',  'TELP', 'ML',  3),
    ('Piel',          'PIEL', 'M2',  4),
    ('Tapicería',     'TAP',  'SRV', 5),
    ('Carpintería',   'CARP', 'SRV', 6),
    ('Herrería',      'HERR', 'PZA', 7),
    ('Tejido',        'TEJ',  'PZA', 8),
    ('Piedra',        'PIED', 'M2',  9),
    ('Cristales',     'CRIS', 'PZA', 10)
) as v(name, code, unit, ord)
where not exists (select 1 from material_types t where lower(t.name) = lower(v.name));

update material_types t set sort_order = v.ord, active = true
from (values ('madera', 1), ('tela estándar', 2), ('tela premium', 3), ('piel', 4), ('tapicería', 5),
             ('carpintería', 6), ('herrería', 7), ('tejido', 8), ('piedra', 9), ('cristales', 10)) as v(name, ord)
where lower(t.name) = v.name;

-- Otros tipos sin materiales se desactivan (no se borran)
update material_types t set active = false
where lower(t.name) not in ('madera', 'tela estándar', 'tela premium', 'piel', 'tapicería', 'carpintería',
                            'herrería', 'tejido', 'piedra', 'cristales')
  and not exists (select 1 from materials m where m.material_type_id = t.id);

-- ---------------------------------------------------------------------
-- Materiales: código opcional; precio pendiente (NULL) distinto de cero
-- ---------------------------------------------------------------------
alter table materials alter column code drop not null;
alter table materials alter column unit_price drop default;
alter table materials alter column unit_price drop not null;

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V9', 'MATERIAL', m.id, 'El material «' || m.name || '» tenía precio $0 (valor predeterminado anterior). Se marcó como precio pendiente de configurar.'
from materials m where m.unit_price = 0;
update materials set unit_price = null where unit_price = 0;

-- ---------------------------------------------------------------------
-- Reglas de precio: asociadas directamente a un material
-- ---------------------------------------------------------------------
alter table pricing_rules add column reference_price numeric(14,4);
alter table pricing_rules add constraint ck_rules_reference check (reference_price is null or reference_price > 0);

alter table pricing_rules drop constraint ck_rules_type;
alter table pricing_rules add constraint ck_rules_type check (rule_type in (
    'UNIT_PRICE','PERCENTAGE','FIXED_AMOUNT','PER_UNIT','NO_CHANGE',
    -- tipos históricos (sólo lectura)
    'PERCENT_OF_UNIT_PRICE','MATERIAL_SUBSTITUTION','REPLACE_COMPONENT'));
alter table pricing_rules drop constraint ck_rules_base;
alter table pricing_rules add constraint ck_rules_base check (base_type in (
    'MATERIAL_UNIT_PRICE','REFERENCE_PRICE','CONSUMED_QUANTITY','NONE',
    -- bases históricas (sólo lectura)
    'BASE_COST','COMPONENT'));

-- "% sobre precio por unidad" equivale ahora a PERCENTAGE con base explícita en el precio del material
update pricing_rules set rule_type = 'PERCENTAGE', base_type = 'MATERIAL_UNIT_PRICE'
where rule_type = 'PERCENT_OF_UNIT_PRICE' and target_type = 'MATERIAL';

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V9', 'PRICING_RULE', r.id, 'La regla «' || r.name || '» dependía de características, rangos comerciales, tamaños o del costo base manual. Se desactivó; vuelve a crearla sobre un material concreto si sigue vigente.'
from pricing_rules r
where r.active and (r.target_type <> 'MATERIAL' or r.size_id is not null
    or r.rule_type in ('PERCENT_OF_UNIT_PRICE','MATERIAL_SUBSTITUTION','REPLACE_COMPONENT')
    or r.base_type in ('BASE_COST','COMPONENT'));
update pricing_rules set active = false
where active and (target_type <> 'MATERIAL' or size_id is not null
    or rule_type in ('PERCENT_OF_UNIT_PRICE','MATERIAL_SUBSTITUTION','REPLACE_COMPONENT')
    or base_type in ('BASE_COST','COMPONENT'));

-- Una sola regla activa por material y alcance (global o producto)
insert into migration_notes (migration, entity_type, entity_id, note)
select 'V9', 'PRICING_RULE', r.id, 'La regla «' || r.name || '» duplicaba otra regla activa del mismo material y alcance. Se desactivó para no calcular dos veces el material.'
from pricing_rules r
where r.active and exists (select 1 from pricing_rules o where o.active and o.material_id = r.material_id
                           and coalesce(o.product_id, 0) = coalesce(r.product_id, 0) and o.id < r.id);
update pricing_rules r set active = false
where r.active and exists (select 1 from pricing_rules o where o.active and o.material_id = r.material_id
                           and coalesce(o.product_id, 0) = coalesce(r.product_id, 0) and o.id < r.id);

create unique index ux_rules_material_scope on pricing_rules (material_id, coalesce(product_id, 0)) where active;

-- ---------------------------------------------------------------------
-- Productos
-- ---------------------------------------------------------------------
alter table products alter column name drop not null;

alter table products
    add column manufacturing_time_value integer,
    add column manufacturing_time_max   integer,
    add column manufacturing_time_unit  varchar(10),
    add column custom_dimensions_enabled boolean not null default false,
    add column reference_dimension       varchar(10),
    add column adjustment_method         varchar(20) not null default 'PROPORTIONAL',
    add column reference_cost_source     varchar(20) not null default 'MATERIALS',
    add column supplier_reference_cost   numeric(14,4),
    add column custom_min_measure        numeric(10,2),
    add column custom_max_measure        numeric(10,2);

update products set manufacturing_time_value = manufacturing_days, manufacturing_time_unit = 'DAYS'
where manufacturing_days is not null and manufacturing_days > 0;

alter table products
    add constraint ck_products_time_unit check (manufacturing_time_unit is null or manufacturing_time_unit in ('DAYS','WEEKS','MONTHS')),
    add constraint ck_products_time_pair check ((manufacturing_time_value is null) = (manufacturing_time_unit is null)),
    add constraint ck_products_time_value check (manufacturing_time_value is null or manufacturing_time_value > 0),
    add constraint ck_products_time_max check (manufacturing_time_max is null or (manufacturing_time_value is not null and manufacturing_time_max >= manufacturing_time_value)),
    add constraint ck_products_ref_dimension check (reference_dimension is null or reference_dimension in ('LENGTH','WIDTH','HEIGHT','DIAMETER')),
    add constraint ck_products_adjustment check (adjustment_method in ('PROPORTIONAL','BY_COMPONENTS')),
    add constraint ck_products_ref_source check (reference_cost_source in ('MATERIALS','SUPPLIER')),
    add constraint ck_products_supplier_cost check (supplier_reference_cost is null or supplier_reference_cost > 0),
    add constraint ck_products_custom_range check (custom_min_measure is null or custom_max_measure is null or custom_max_measure >= custom_min_measure),
    add constraint ck_products_custom_config check (not custom_dimensions_enabled or reference_dimension is not null);

-- Profundidad deja de ser un campo independiente: se conserva la columna y, si no hay ancho, se usa como ancho.
insert into migration_notes (migration, entity_type, entity_id, note)
select 'V9', 'PRODUCT', p.id, 'Producto ' || p.base_code || ': la profundidad (' || p.depth || ') se copió al ancho porque el ancho estaba vacío.'
from products p where p.width is null and p.depth is not null;
update products set width = depth where width is null and depth is not null;

-- El precio comercial fijo y el costo base manual quedan como referencia histórica (columnas conservadas).
insert into migration_notes (migration, entity_type, entity_id, note)
select 'V9', 'PRODUCT', p.id, 'Producto ' || p.base_code || ': tenía precio comercial fijo ($' || p.fixed_price || '). Se conserva como referencia histórica; completa su composición de materiales para cotizarlo.'
from products p where p.pricing_mode = 'FIXED_PRICE';
insert into migration_notes (migration, entity_type, entity_id, note)
select 'V9', 'PRODUCT', p.id, 'Producto ' || p.base_code || ': tenía costo base manual ($' || p.base_cost || '). Se conserva como referencia histórica; completa su composición de materiales.'
from products p where p.base_cost is not null;
update products set pricing_mode = 'COST_PLUS' where pricing_mode = 'FIXED_PRICE';

-- Composición de materiales (checklist del producto)
create table product_materials (
    id          bigserial primary key,
    product_id  bigint        not null references products (id) on delete cascade,
    material_id bigint        not null references materials (id),
    quantity    numeric(12,4) not null,
    unit_code   varchar(10)   not null references measurement_units (code),
    scaling     varchar(10)   not null default 'LINEAR',
    sort_order  integer       not null default 0,
    created_at  timestamptz   not null default now(),
    updated_at  timestamptz   not null default now(),
    constraint ux_product_materials unique (product_id, material_id),
    constraint ck_product_materials_qty check (quantity > 0),
    constraint ck_product_materials_scaling check (scaling in ('LINEAR','AREA','FIXED'))
);
create index ix_product_materials_material on product_materials (material_id);

-- ---------------------------------------------------------------------
-- Clientes: sólo WhatsApp como contacto telefónico
-- ---------------------------------------------------------------------
insert into migration_notes (migration, entity_type, entity_id, note)
select 'V9', 'CUSTOMER', c.id, 'Cliente ' || c.first_name || ': el teléfono «' || c.phone || '» se copió a WhatsApp (estaba vacío).'
from customers c
where (c.whatsapp is null or btrim(c.whatsapp) = '') and c.phone is not null
  and length(regexp_replace(c.phone, '[^0-9]', '', 'g')) >= 10;
update customers set whatsapp = phone
where (whatsapp is null or btrim(whatsapp) = '') and phone is not null
  and length(regexp_replace(phone, '[^0-9]', '', 'g')) >= 10;

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V9', 'CUSTOMER', c.id, 'Cliente ' || c.first_name || ': el teléfono histórico «' || c.phone || '» se conserva en la base de datos pero no se copió a WhatsApp ('
       || case when c.whatsapp is not null and btrim(c.whatsapp) <> '' then 'ya tenía WhatsApp' else 'formato no compatible' end || ').'
from customers c
where c.phone is not null and btrim(c.phone) <> '' and c.phone is distinct from c.whatsapp;
create index ix_customers_whatsapp on customers (whatsapp);

-- ---------------------------------------------------------------------
-- Cotizaciones: IVA por interruptor, PDF y medidas personalizadas
-- ---------------------------------------------------------------------
alter table quotations
    add column apply_tax   boolean not null default true,
    add column pdf_options text;
update quotations set apply_tax = (tax_rate > 0);

alter table quotation_items
    add column custom_dimensions        boolean not null default false,
    add column dimension_unit           varchar(10),
    add column original_length          numeric(10,2),
    add column original_width           numeric(10,2),
    add column original_height          numeric(10,2),
    add column original_diameter        numeric(10,2),
    add column requested_length         numeric(10,2),
    add column requested_width          numeric(10,2),
    add column requested_height         numeric(10,2),
    add column requested_diameter       numeric(10,2),
    add column reference_dimension      varchar(10),
    add column original_measure         numeric(12,4),
    add column requested_measure        numeric(12,4),
    add column adjustment_factor        numeric(14,8),
    add column adjustment_method        varchar(20),
    add column reference_cost           numeric(14,4),
    add column reference_cost_source    varchar(20),
    add column adjusted_cost            numeric(14,4),
    add column calculated_at            timestamptz,
    add column original_dimensions_text varchar(300),
    add column materials_text           varchar(2000),
    add column manufacturing_time_text  varchar(80);

-- ---------------------------------------------------------------------
-- Pedidos: copia completa de la cotización aceptada
-- ---------------------------------------------------------------------
alter table orders
    add column products_subtotal numeric(14,2) not null default 0,
    add column discount_amount   numeric(14,2) not null default 0,
    add column freight_amount    numeric(14,2) not null default 0,
    add column packaging_amount  numeric(14,2) not null default 0,
    add column tax_base          numeric(14,2) not null default 0,
    add column apply_tax         boolean       not null default true,
    add column tax_rate          numeric(7,4)  not null default 0,
    add column advance_percent   numeric(7,4)  not null default 0,
    add column terms_snapshot    text,
    add column quotation_notes   varchar(2000),
    add column pdf_options       text;

update orders o set
    products_subtotal = q.products_subtotal,
    discount_amount   = q.line_discounts_total + q.general_discount_amount,
    freight_amount    = q.freight_amount,
    packaging_amount  = q.packaging_amount,
    tax_base          = q.tax_base,
    apply_tax         = q.tax_rate > 0,
    tax_rate          = q.tax_rate,
    advance_percent   = q.advance_percent,
    terms_snapshot    = q.terms_snapshot,
    quotation_notes   = q.notes
from quotations q where q.id = o.quotation_id;

alter table order_items
    add column category_name            varchar(120),
    add column image_file_id            bigint references stored_files (id),
    add column gross_amount             numeric(14,2),
    add column discount_amount          numeric(14,2) not null default 0,
    add column custom_dimensions        boolean not null default false,
    add column dimension_unit           varchar(10),
    add column original_length          numeric(10,2),
    add column original_width           numeric(10,2),
    add column original_height          numeric(10,2),
    add column original_diameter        numeric(10,2),
    add column requested_length         numeric(10,2),
    add column requested_width          numeric(10,2),
    add column requested_height         numeric(10,2),
    add column requested_diameter       numeric(10,2),
    add column reference_dimension      varchar(10),
    add column original_measure         numeric(12,4),
    add column requested_measure        numeric(12,4),
    add column adjustment_factor        numeric(14,8),
    add column adjustment_method        varchar(20),
    add column reference_cost           numeric(14,4),
    add column reference_cost_source    varchar(20),
    add column adjusted_cost            numeric(14,4),
    add column calculated_at            timestamptz,
    add column original_dimensions_text varchar(300),
    add column materials_text           varchar(2000),
    add column manufacturing_time_text  varchar(80);

update order_items oi set
    category_name   = qi.category_name,
    image_file_id   = qi.image_file_id,
    gross_amount    = qi.gross_amount,
    discount_amount = qi.discount_amount
from quotation_items qi where qi.id = oi.quotation_item_id;
update order_items set gross_amount = net_amount where gross_amount is null;

-- ---------------------------------------------------------------------
-- Módulos retirados: características/variantes e importación de datos
-- (las tablas históricas se conservan; se retiran los permisos activos)
-- ---------------------------------------------------------------------
delete from role_permissions where permission_code in ('ATTRIBUTES_MANAGE', 'IMPORTS_MANAGE');
delete from permissions where code in ('ATTRIBUTES_MANAGE', 'IMPORTS_MANAGE');

-- ---------------------------------------------------------------------
-- Condiciones de venta del catálogo oficial (sólo se reemplazan los textos
-- iniciales que seguían pendientes de validar; los editados se respetan)
-- ---------------------------------------------------------------------
update commercial_terms set title = 'Fabricación y tiempo de entrega',
    body = 'Todos los muebles se fabrican sobre pedido. El tiempo estimado de fabricación es de 8 a 10 semanas a partir de la confirmación del anticipo.'
where title = 'Tiempo de entrega' and body like '%Pendiente de validar%';
update commercial_terms set title = 'Anticipo y liquidación',
    body = 'Para confirmar el pedido se requiere un anticipo del 60% del total. El 40% restante se liquida antes del embarque o de la entrega.'
where title = 'Anticipo y liquidación' and body like '%Pendiente de validar%';
update commercial_terms set
    body = 'Garantía limitada de un año por defectos de fabricación. No cubre daños por uso inadecuado, exposición a la intemperie o falta de los cuidados recomendados.'
where title = 'Garantía' and body like '%pendiente de proporcionar%';
update commercial_terms set
    body = 'Los precios publicados no incluyen IVA. La entrega es gratuita dentro de la Zona Metropolitana de Guadalajara en las condiciones indicadas por Barbaro; las entregas foráneas y maniobras especiales se cotizan por separado.'
where title = 'Condiciones de entrega' and body like '%pendiente de proporcionar%';
update commercial_terms set body = replace(body, ' [Pendiente de validar por BÁRBARO]', '')
where body like '%[Pendiente de validar por BÁRBARO]%';
