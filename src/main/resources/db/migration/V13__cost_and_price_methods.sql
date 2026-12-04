-- =====================================================================
-- V13 · Método de costo de fabricación y método de precio de venta (independientes)
--
--   * products.cost_method: AUTOMATIC (materiales), MANUAL (importes manuales / presupuestos),
--     MIXED (presupuestos + materiales automáticos).
--   * products.price_method: AUTOMATIC (estrategia comercial) o MANUAL (precio establecido por la administradora).
--   * product_cost_items: presupuestos y costos de fabricación por producto (varios proveedores, varios conceptos).
--     Es un PRESUPUESTO DE REFERENCIA: no es una orden a proveedor ni un pago, y no genera movimientos financieros.
--   * product_materials.cost_mode: AUTOMATIC (cantidad × precio), MANUAL (importe del material en este producto),
--     INCLUDED (incluido en un presupuesto: no se suma), INFORMATIVE (sólo describe el mueble).
--   * Costo logístico combinado (flete y embalaje en un solo importe, sin dividirlo).
--
-- Sólo agrega columnas y tablas. Los productos existentes conservan su cálculo actual:
--   cost_method = AUTOMATIC, price_method = AUTOMATIC, y los materiales con precio por mueble
--   (cost_basis = PER_PRODUCT) pasan a cost_mode = MANUAL con el mismo importe (product_cost).
-- No se activan precios manuales ni se modifica ningún importe.
-- =====================================================================

alter table products add column cost_method varchar(12) not null default 'AUTOMATIC';
alter table products add constraint ck_products_cost_method check (cost_method in ('AUTOMATIC','MANUAL','MIXED'));

alter table products add column price_method varchar(12) not null default 'AUTOMATIC';
alter table products add constraint ck_products_price_method check (price_method in ('AUTOMATIC','MANUAL'));

alter table products add column manual_price numeric(14,2);
alter table products add constraint ck_products_manual_price check (manual_price is null or manual_price > 0);
alter table products add column manual_price_source varchar(20);
alter table products add constraint ck_products_manual_price_source
    check (manual_price_source is null or manual_price_source in ('MANUAL','SUGGESTED','CATALOG','FILE'));

-- Flete y embalaje combinados ("Flete y emplaye"): un solo importe, nunca se divide.
alter table products add column logistics_cost numeric(14,4) not null default 0;
alter table products add constraint ck_products_logistics_cost check (logistics_cost >= 0);
alter table products add column logistics_mode varchar(20) not null default 'IN_COST';
alter table products add constraint ck_products_logistics_mode check (logistics_mode in ('IN_COST','SEPARATE_CHARGE','ABSORBED'));

-- Estado de validación de los datos económicos y su origen (p. ej. archivo/hoja/fila)
alter table products add column cost_validation varchar(24);
alter table products add constraint ck_products_cost_validation
    check (cost_validation is null or cost_validation in ('CONFIRMED','FILE_PENDING_VALIDATION'));
alter table products add column economic_source varchar(500);

comment on column products.manual_price is 'Precio de venta sin IVA establecido por la administradora (price_method = MANUAL). No se recalcula al cambiar costos.';
comment on column products.logistics_cost is 'Flete y embalaje combinados en un solo importe (no se divide).';

-- ---------------------------------------------------------------------
-- Presupuestos y costos de fabricación del producto
-- ---------------------------------------------------------------------
create table product_cost_items (
    id                bigserial primary key,
    product_id        bigint        not null references products(id) on delete cascade,
    supplier_id       bigint        references suppliers(id),
    material_id       bigint        references materials(id),
    concept           varchar(200)  not null,
    cost_type         varchar(20)   not null default 'SUPPLIER_BUDGET',
    amount            numeric(14,4),
    quantity          numeric(12,4) not null default 1,
    scaling           varchar(12)   not null default 'LINEAR',
    budget_date       date,
    budget_reference  varchar(120),
    validation_status varchar(24)   not null default 'CONFIRMED',
    source_reference  varchar(500),
    notes             varchar(500),
    sort_order        int           not null default 0,
    active            boolean       not null default true,
    created_at        timestamptz   not null default now(),
    updated_at        timestamptz   not null default now(),
    created_by        bigint,
    updated_by        bigint,
    constraint ck_cost_items_type check (cost_type in ('SUPPLIER_BUDGET','MANUFACTURING','MATERIAL','SERVICE','OTHER')),
    constraint ck_cost_items_amount check (amount is null or amount >= 0),
    constraint ck_cost_items_quantity check (quantity > 0),
    constraint ck_cost_items_scaling check (scaling in ('LINEAR','AREA','FIXED','MANUAL')),
    constraint ck_cost_items_validation check (validation_status in ('CONFIRMED','FILE_PENDING_VALIDATION'))
);
create index ix_cost_items_product on product_cost_items(product_id);
create index ix_cost_items_supplier on product_cost_items(supplier_id);
create unique index ux_cost_items_source on product_cost_items(product_id, source_reference) where source_reference is not null;

comment on table product_cost_items is 'Presupuesto de referencia por producto. NO es una orden ni un pago a proveedor.';
comment on column product_cost_items.amount is 'Importe unitario del concepto (total = amount × quantity). NULL = pendiente, nunca cero.';

-- ---------------------------------------------------------------------
-- Participación económica de cada material del producto
-- ---------------------------------------------------------------------
alter table product_materials add column cost_mode varchar(12) not null default 'AUTOMATIC';
update product_materials set cost_mode = 'MANUAL' where cost_basis = 'PER_PRODUCT';
alter table product_materials add constraint ck_product_materials_cost_mode
    check (cost_mode in ('AUTOMATIC','MANUAL','INCLUDED','INFORMATIVE'));
alter table product_materials add column included_in_cost_item_id bigint references product_cost_items(id) on delete set null;

alter table product_materials drop constraint ck_product_materials_qty;
alter table product_materials add constraint ck_product_materials_qty check (cost_mode <> 'AUTOMATIC' or quantity > 0);

comment on column product_materials.cost_mode is 'AUTOMATIC: cantidad × precio. MANUAL: importe propio en product_cost. INCLUDED: ya incluido en un presupuesto. INFORMATIVE: no interviene en el costo.';

-- ---------------------------------------------------------------------
-- Personalización de la partida de cotización (tela, consumos, costos, precio especial)
-- ---------------------------------------------------------------------
alter table quotation_items add column pricing_overrides text;
comment on column quotation_items.pricing_overrides is 'JSON con la personalización de la partida. Sólo afecta a la partida, nunca al producto.';
