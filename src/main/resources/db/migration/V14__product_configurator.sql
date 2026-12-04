-- =====================================================================
-- V14 · Producto base personalizable (reunión con la clienta, diciembre de 2026)
--   * Mano de obra fija por producto (carpintería, tapicería, otros) con proveedor opcional.
--   * Opciones personalizables por producto (tela, madera, otros materiales) con consumo,
--     tipos permitidos, materiales compatibles, importe por mueble y material predeterminado.
--   * Modalidades de precio: calculado, precio base + ajustes por personalización, precio fijo.
--   * Flete y emplaye ajustables al cotizar (sin duplicar importes).
--   * Configuración elegida por partida (cotización y pedido) como copia histórica.
--   * Tarifas generales por tipo de material y bitácora de cambios de precio.
--   * Precio confirmado de telas: estándar $500 / premium $1,000 por metro lineal.
--   * Servicio que presta cada proveedor (para distinguir proveedor ↔ concepto).
--   * Huella de archivos para evitar cargas duplicadas.
-- Se aplica después de V12 (precisión del porcentaje) y V13 (métodos de costo y precio), respetando sus columnas.
-- NO se eliminan tablas, columnas ni documentos. Las cotizaciones y pedidos emitidos no se recalculan.
-- Todo lo que no puede resolverse con certeza se registra en migration_notes para revisión manual.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Productos: modalidad de precio, precio base y flete/emplaye ajustables
-- ---------------------------------------------------------------------
alter table products drop constraint ck_products_pricing_mode;
alter table products add constraint ck_products_pricing_mode
    check (pricing_mode in ('COST_PLUS', 'BASE_PLUS_OPTIONS', 'FIXED_PRICE'));
alter table products
    add column base_price           numeric(14,2),
    add column freight_adjustable   boolean not null default false,
    add column packaging_adjustable boolean not null default false;
alter table products add constraint ck_products_base_price check (base_price is null or base_price > 0);

comment on column products.pricing_mode is
    'COST_PLUS: precio calculado (costo + estrategia de ganancia). BASE_PLUS_OPTIONS: precio base de la configuración predeterminada + ajustes por personalización. FIXED_PRICE: precio fijo (la personalización no cambia el precio).';
comment on column products.base_price is 'Precio comercial base (sin IVA) para BASE_PLUS_OPTIONS y FIXED_PRICE. NULL = pendiente.';

-- ---------------------------------------------------------------------
-- 2. Mano de obra fija del producto
-- ---------------------------------------------------------------------
create table product_labor (
    id          bigserial primary key,
    product_id  bigint        not null references products (id) on delete cascade,
    concept     varchar(20)   not null,
    label       varchar(120)  not null,
    amount      numeric(14,4),
    supplier_id bigint references suppliers (id),
    notes       varchar(500),
    sort_order  integer       not null default 0,
    created_at  timestamptz   not null default now(),
    updated_at  timestamptz   not null default now(),
    constraint ck_product_labor_concept check (concept in ('CARPENTRY', 'UPHOLSTERY', 'OTHER')),
    constraint ck_product_labor_amount check (amount is null or amount >= 0)
);
create index ix_product_labor_product on product_labor (product_id);
create unique index ux_product_labor_concept on product_labor (product_id, concept) where concept <> 'OTHER';
comment on column product_labor.amount is 'Importe fijo por mueble. NULL = pendiente de configurar (impide cotizar).';

-- ---------------------------------------------------------------------
-- 3. Opciones personalizables del producto
-- ---------------------------------------------------------------------
create table product_options (
    id                  bigserial primary key,
    product_id          bigint        not null references products (id) on delete cascade,
    kind                varchar(12)   not null,
    label               varchar(80)   not null,
    pricing             varchar(12)   not null,
    quantity            numeric(12,4),
    unit_code           varchar(10) references measurement_units (code),
    scaling             varchar(10)   not null default 'LINEAR',
    default_material_id bigint references materials (id),
    required            boolean       not null default true,
    sort_order          integer       not null default 0,
    created_at          timestamptz   not null default now(),
    updated_at          timestamptz   not null default now(),
    constraint ck_product_options_kind check (kind in ('FABRIC', 'WOOD', 'MATERIAL')),
    constraint ck_product_options_pricing check (pricing in ('CONSUMPTION', 'PER_PRODUCT')),
    constraint ck_product_options_scaling check (scaling in ('LINEAR', 'AREA', 'FIXED')),
    constraint ck_product_options_qty check (pricing <> 'CONSUMPTION' or (quantity is not null and quantity > 0))
);
create index ix_product_options_product on product_options (product_id);
comment on column product_options.pricing is
    'CONSUMPTION: consumo × precio vigente del material (telas). PER_PRODUCT: importe particular por material en este mueble (maderas).';

-- Tipos de material permitidos (p. ej. Tela estándar + Tela premium)
create table product_option_types (
    option_id        bigint not null references product_options (id) on delete cascade,
    material_type_id bigint not null references material_types (id),
    primary key (option_id, material_type_id)
);

-- Materiales compatibles explícitos (si hay, restringen la lista) e importe por mueble (PER_PRODUCT)
create table product_option_materials (
    option_id    bigint        not null references product_options (id) on delete cascade,
    material_id  bigint        not null references materials (id),
    product_cost numeric(14,4),
    sort_order   integer       not null default 0,
    primary key (option_id, material_id),
    constraint ck_option_materials_cost check (product_cost is null or product_cost >= 0)
);
create index ix_option_materials_material on product_option_materials (material_id);
comment on column product_option_materials.product_cost is
    'Importe de este material en este mueble (PER_PRODUCT). NULL = pendiente: no se puede elegir al cotizar hasta configurarlo.';

-- ---------------------------------------------------------------------
-- 4. Configuración elegida por partida (copia histórica, sin llaves a la configuración vigente)
-- ---------------------------------------------------------------------
create table quotation_item_components (
    id                 bigserial primary key,
    item_id            bigint        not null references quotation_items (id) on delete cascade,
    kind               varchar(12)   not null,
    concept            varchar(20),
    option_id          bigint,
    label              varchar(150)  not null,
    material_id        bigint,
    material_name      varchar(150),
    material_type_name varchar(80),
    supplier_id        bigint,
    supplier_name      varchar(200),
    quantity           numeric(14,4),
    unit_code          varchar(10),
    unit_price         numeric(14,4),
    amount             numeric(14,4),
    charge_mode        varchar(20),
    fixed              boolean       not null default false,
    adjusted           boolean       not null default false,
    sort_order         integer       not null default 0,
    constraint ck_qic_kind check (kind in ('LABOR', 'OPTION', 'MATERIAL', 'FREIGHT', 'PACKAGING'))
);
create index ix_qic_item on quotation_item_components (item_id);

create table order_item_components (
    id                 bigserial primary key,
    order_item_id      bigint        not null references order_items (id) on delete cascade,
    kind               varchar(12)   not null,
    concept            varchar(20),
    option_id          bigint,
    label              varchar(150)  not null,
    material_id        bigint,
    material_name      varchar(150),
    material_type_name varchar(80),
    supplier_id        bigint,
    supplier_name      varchar(200),
    quantity           numeric(14,4),
    unit_code          varchar(10),
    unit_price         numeric(14,4),
    amount             numeric(14,4),
    charge_mode        varchar(20),
    fixed              boolean       not null default false,
    adjusted           boolean       not null default false,
    sort_order         integer       not null default 0,
    constraint ck_oic_kind check (kind in ('LABOR', 'OPTION', 'MATERIAL', 'FREIGHT', 'PACKAGING'))
);
create index ix_oic_item on order_item_components (order_item_id);

-- ---------------------------------------------------------------------
-- 5. Proveedores: servicio que proporcionan (distinto del concepto de costo)
-- ---------------------------------------------------------------------
alter table suppliers add column service_type varchar(20);
alter table suppliers add constraint ck_suppliers_service
    check (service_type is null or service_type in ('CARPENTRY', 'UPHOLSTERY', 'FREIGHT', 'PACKAGING', 'MATERIALS', 'OTHER'));
comment on column suppliers.service_type is 'Servicio que presta el proveedor. NULL = pendiente de clasificar (la clienta entregará la lista unificada).';

-- Relaciones confirmadas en la reunión: Miguel → tapicería, Félix → flete.
-- Sólo se asignan si hay exactamente un proveedor con ese nombre y aún no tiene servicio; si no, se reporta.
update suppliers s set service_type = 'UPHOLSTERY'
where s.service_type is null and lower(s.trade_name) ~ '^miguel([^a-z]|$)'
  and (select count(*) from suppliers x where lower(x.trade_name) ~ '^miguel([^a-z]|$)') = 1;
update suppliers s set service_type = 'FREIGHT'
where s.service_type is null and lower(s.trade_name) ~ '^f[eé]lix([^a-z]|$)'
  and (select count(*) from suppliers x where lower(x.trade_name) ~ '^f[eé]lix([^a-z]|$)') = 1;
insert into migration_notes (migration, entity_type, entity_id, note)
select 'V14', 'SUPPLIER_REVIEW', s.id, 'Proveedor «' || s.trade_name || '»: hay varios registros con el mismo nombre. Confirma cuál presta '
       || case when lower(s.trade_name) ~ '^miguel' then 'tapicería' else 'flete' end || ' antes de clasificarlo.'
from suppliers s
where (lower(s.trade_name) ~ '^miguel([^a-z]|$)' and (select count(*) from suppliers x where lower(x.trade_name) ~ '^miguel([^a-z]|$)') > 1)
   or (lower(s.trade_name) ~ '^f[eé]lix([^a-z]|$)' and (select count(*) from suppliers x where lower(x.trade_name) ~ '^f[eé]lix([^a-z]|$)') > 1);

-- ---------------------------------------------------------------------
-- 6. Tipos de material: tarifa general y actualización masiva
-- ---------------------------------------------------------------------
alter table material_types
    add column standard_price numeric(14,4),
    add column bulk_pricing   boolean not null default false;
alter table material_types add constraint ck_material_types_standard_price check (standard_price is null or standard_price > 0);
comment on column material_types.standard_price is 'Tarifa general por unidad para todos los materiales del tipo (sólo si bulk_pricing).';

create table material_price_changes (
    id               bigserial primary key,
    material_id      bigint        not null references materials (id),
    material_type_id bigint        not null references material_types (id),
    previous_price   numeric(14,4),
    new_price        numeric(14,4) not null,
    previous_unit    varchar(10),
    new_unit         varchar(10),
    source           varchar(20)   not null,
    batch_id         varchar(40)   not null,
    changed_by       bigint references users (id),
    created_at       timestamptz   not null default now(),
    constraint ck_price_changes_source check (source in ('MIGRATION_V14', 'BULK_UPDATE')),
    constraint ck_price_changes_price check (new_price > 0)
);
create index ix_price_changes_material on material_price_changes (material_id);
create index ix_price_changes_batch on material_price_changes (batch_id);

-- Tipo «Cantera»: se prepara la clasificación vacía (sin variedades ni precios inventados) sólo si no existe.
insert into material_types (name, code, default_unit, sort_order, active, cost_basis)
select 'Cantera', case when exists (select 1 from material_types where code = 'CANT') then 'CANTN' else 'CANT' end, null, 11, true, 'PER_UNIT'
where not exists (select 1 from material_types where lower(name) = 'cantera');
insert into migration_notes (migration, entity_type, entity_id, note)
select 'V14', 'MATERIAL_REVIEW', m.id, 'El material «' || m.name || '» está clasificado como «' || t.name
       || '». Existe ahora el tipo «Cantera»: confirma si debe reclasificarse cuando Barbaro entregue la lista de variedades.'
from materials m join material_types t on t.id = m.material_type_id
where lower(m.name) like '%cantera%' and lower(t.name) <> 'cantera';

-- ---------------------------------------------------------------------
-- 7. Telas: tarifa confirmada por la clienta (estándar $500, premium $1,000 por metro lineal)
--    Se identifican por el TIPO de material (código TELS/TELP o nombre exacto del tipo), no por el nombre del material.
--    Se excluyen (y reportan) los materiales con clasificación pendiente en el catálogo y los que usan otra unidad
--    con cantidades ya capturadas en productos. Se conserva todo lo demás (nombre, fotografía, proveedor, id).
-- ---------------------------------------------------------------------
create temporary table v14_fabric_types on commit drop as
select t.id, case when t.code = 'TELS' or lower(t.name) = 'tela estándar' then 500.0000 else 1000.0000 end as price
from material_types t
where t.code in ('TELS', 'TELP') or lower(t.name) in ('tela estándar', 'tela premium');

update material_types t set standard_price = f.price, bulk_pricing = true, default_unit = 'ML'
from v14_fabric_types f where f.id = t.id;

create temporary table v14_fabric_eligible on commit drop as
select m.id, m.material_type_id, m.unit_price as previous_price, m.unit_code as previous_unit, f.price
from materials m
join v14_fabric_types f on f.id = m.material_type_id
where not exists (select 1 from catalog_material_sources s where s.material_id = m.id and s.classification_pending)
  and (m.unit_code = 'ML' or not exists (select 1 from product_materials pm where pm.material_id = m.id and pm.unit_code <> 'ML'));

insert into material_price_changes (material_id, material_type_id, previous_price, new_price, previous_unit, new_unit, source, batch_id)
select e.id, e.material_type_id, e.previous_price, e.price, e.previous_unit, 'ML', 'MIGRATION_V14', 'V14'
from v14_fabric_eligible e
where e.previous_price is distinct from e.price or e.previous_unit <> 'ML';

update materials m set unit_price = e.price, unit_code = 'ML', updated_at = now()
from v14_fabric_eligible e where e.id = m.id;

update catalog_material_sources s set unit_confirmed = true
where s.material_id in (select id from v14_fabric_eligible);

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V14', 'MATERIAL_PRICE', null,
       'Tarifa de telas aplicada: ' || count(*) filter (where e.price = 500) || ' telas estándar a $500.00 y '
       || count(*) filter (where e.price = 1000) || ' telas premium a $1,000.00 por metro lineal ('
       || (select count(*) from material_price_changes where batch_id = 'V14') || ' registros cambiaron de precio o unidad).'
from v14_fabric_eligible e;

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V14', 'MATERIAL_REVIEW', m.id, 'La tela «' || m.name || '» (' || t.name || ') tiene la clasificación pendiente de confirmar en el catálogo. '
       || 'No se le aplicó la tarifa general; confírmala y aplica la tarifa desde Materiales.'
from materials m join material_types t on t.id = m.material_type_id
where t.id in (select id from v14_fabric_types)
  and exists (select 1 from catalog_material_sources s where s.material_id = m.id and s.classification_pending);

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V14', 'MATERIAL_REVIEW', m.id, 'La tela «' || m.name || '» usa la unidad ' || m.unit_code
       || ' y ya tiene cantidades capturadas en productos. No se cambió su precio ni su unidad: revísala manualmente.'
from materials m
where m.material_type_id in (select id from v14_fabric_types)
  and m.id not in (select id from v14_fabric_eligible)
  and not exists (select 1 from catalog_material_sources s where s.material_id = m.id and s.classification_pending);

-- Materiales cuyo nombre sugiere «estándar» o «premium» pero cuyo tipo no es tela estándar/premium: no se reclasifican.
insert into migration_notes (migration, entity_type, entity_id, note)
select 'V14', 'MATERIAL_REVIEW', m.id, 'El material «' || m.name || '» menciona estándar/premium en su nombre pero está clasificado como «'
       || t.name || '». No se reclasificó ni se cambió su precio.'
from materials m join material_types t on t.id = m.material_type_id
where (m.name ~* 'est[aá]ndar|standard|premium') and t.id not in (select id from v14_fabric_types);

-- ---------------------------------------------------------------------
-- 8. Composición existente → mano de obra fija y opciones personalizables
--    Carpintería y tapicería pasan a «Mano de obra fija»; telas estándar/premium y maderas pasan a
--    «Opciones personalizables» con el material actual como predeterminado y el mismo consumo/importe.
--    Pieles, herrería, piedras, cristales y demás se conservan como materiales fijos del producto.
-- ---------------------------------------------------------------------
--    Compatibilidad con V13 (métodos de costo): sólo se migran los renglones que HOY suman al costo
--    (MANUAL siempre; AUTOMATIC con método automático o mixto). Los incluidos en un presupuesto, informativos,
--    los de productos con costo manual que no suman y los de productos con costo de proveedor como referencia se
--    conservan como materiales fijos y se reportan, para no duplicar ni cambiar el costo vigente.
create temporary table v14_rows on commit drop as
select pm.id, pm.product_id, pm.material_id, pm.quantity, pm.unit_code, pm.scaling,
       case when pm.cost_mode = 'MANUAL' then 'PER_PRODUCT' else 'PER_UNIT' end as cost_basis, pm.product_cost, pm.sort_order,
       m.name as material_name, m.unit_price, m.supplier_id,
       case when t.code = 'CARP' or lower(t.name) = 'carpintería' then 'CARPENTRY'
            when t.code = 'TAP' or lower(t.name) = 'tapicería' then 'UPHOLSTERY'
            when t.id in (select id from v14_fabric_types) then 'FABRIC'
            when t.code = 'MAD' or lower(t.name) = 'madera' then 'WOOD' end as target,
       (select r.rule_type from pricing_rules r where r.active and r.material_id = pm.material_id
          and (r.product_id = pm.product_id or r.product_id is null) order by r.product_id nulls last limit 1) as rule_type,
       (select r.value from pricing_rules r where r.active and r.material_id = pm.material_id
          and (r.product_id = pm.product_id or r.product_id is null) order by r.product_id nulls last limit 1) as rule_value
from product_materials pm
join products p on p.id = pm.product_id
join materials m on m.id = pm.material_id
join material_types t on t.id = m.material_type_id
where (pm.cost_mode = 'MANUAL' or (pm.cost_mode = 'AUTOMATIC' and p.cost_method in ('AUTOMATIC', 'MIXED')))
  and not (p.custom_dimensions_enabled and p.reference_cost_source = 'SUPPLIER');

delete from v14_rows where target is null;

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V14', 'PRODUCT', pm.product_id, 'Producto ' || p.base_code || ': «' || m.name || '» se conservó como material fijo ('
       || case when pm.cost_mode in ('INCLUDED', 'INFORMATIVE') then 'incluido en un presupuesto o informativo'
               when p.custom_dimensions_enabled and p.reference_cost_source = 'SUPPLIER' then 'el producto usa el costo del proveedor como referencia'
               else 'no suma con el método de costo del producto' end
       || '). Revísalo si debe pasar a mano de obra fija u opción personalizable.'
from product_materials pm
join products p on p.id = pm.product_id
join materials m on m.id = pm.material_id
join material_types t on t.id = m.material_type_id
where (t.code in ('CARP', 'TAP', 'MAD') or t.id in (select id from v14_fabric_types))
  and pm.id not in (select id from v14_rows);

-- Importe de mano de obra: precio por mueble, o cantidad × precio (o × precio autorizado por regla).
-- Si la regla del material es de otro tipo, el importe queda pendiente y se reporta (no se inventa).
create temporary table v14_labor on commit drop as
select r.*,
       case when r.cost_basis = 'PER_PRODUCT' then r.product_cost
            when r.rule_type is null or r.rule_type = 'NO_CHANGE' then r.quantity * r.unit_price
            when r.rule_type = 'UNIT_PRICE' then r.quantity * r.rule_value
            else null end as amount,
       row_number() over (partition by r.product_id, r.target order by r.sort_order, r.id) as rn,
       count(*) over (partition by r.product_id, r.target) as n
from v14_rows r where r.target in ('CARPENTRY', 'UPHOLSTERY');

insert into product_labor (product_id, concept, label, amount, supplier_id, notes, sort_order)
select l.product_id,
       case when l.rn = 1 then l.target else 'OTHER' end,
       case l.target when 'CARPENTRY' then 'Mano de obra de carpintería' else 'Mano de obra de tapicería' end
           || case when l.rn = 1 then '' else ' (' || l.material_name || ')' end,
       l.amount, l.supplier_id,
       'Migrado desde el material «' || l.material_name || '»'
           || case when l.cost_basis = 'PER_PRODUCT' then ' (precio por mueble)' else ' (' || coalesce(l.quantity::text, '—') || ' × precio)' end,
       case l.target when 'CARPENTRY' then 1 else 2 end * 10 + l.rn::int
from v14_labor l;

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V14', 'PRODUCT', l.product_id, 'Producto ' || p.base_code || ': «' || l.material_name || '» se registró como mano de obra fija'
       || case when l.amount is null then ' con importe PENDIENTE (su regla de precio no permite calcularlo con certeza o no tenía precio). Captúralo en la ficha.'
               else ' por $' || round(l.amount, 2) || '.' end
from v14_labor l join products p on p.id = l.product_id;

-- Telas → opción «Tela» por cada renglón (consumo y tela actual como predeterminada)
create temporary table v14_fabric on commit drop as
select r.*, row_number() over (partition by r.product_id order by r.sort_order, r.id) as rn,
       count(*) over (partition by r.product_id) as n
from v14_rows r where r.target = 'FABRIC';

insert into product_options (product_id, kind, label, pricing, quantity, unit_code, scaling, default_material_id, required, sort_order)
select f.product_id, 'FABRIC', case when f.n = 1 then 'Tela' else 'Tela ' || f.rn end, 'CONSUMPTION',
       coalesce(f.quantity, 1), 'ML', f.scaling, f.material_id, true, f.rn::int
from v14_fabric f;

insert into product_option_types (option_id, material_type_id)
select o.id, ft.id
from product_options o cross join v14_fabric_types ft
where o.kind = 'FABRIC';

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V14', 'PRODUCT', f.product_id, 'Producto ' || p.base_code || ': la tela «' || f.material_name || '» (' || coalesce(f.quantity::text, '1')
       || ' m) pasó a la opción personalizable «' || case when f.n = 1 then 'Tela' else 'Tela ' || f.rn end || '» como predeterminada.'
from v14_fabric f join products p on p.id = f.product_id;

-- Maderas → opción «Madera» (importe por mueble del carpintero o consumo × precio, igual que antes)
create temporary table v14_wood on commit drop as
select r.*, row_number() over (partition by r.product_id order by r.sort_order, r.id) as rn,
       count(*) over (partition by r.product_id) as n
from v14_rows r where r.target = 'WOOD';

insert into product_options (product_id, kind, label, pricing, quantity, unit_code, scaling, default_material_id, required, sort_order)
select w.product_id, 'WOOD', case when w.n = 1 then 'Madera' else 'Madera ' || w.rn end,
       case when w.cost_basis = 'PER_PRODUCT' then 'PER_PRODUCT' else 'CONSUMPTION' end,
       case when w.cost_basis = 'PER_PRODUCT' then null else w.quantity end,
       case when w.cost_basis = 'PER_PRODUCT' then null else w.unit_code end,
       w.scaling, w.material_id, true, 100 + w.rn::int
from v14_wood w;

insert into product_option_materials (option_id, material_id, product_cost, sort_order)
select o.id, w.material_id, case when w.cost_basis = 'PER_PRODUCT' then w.product_cost end, 1
from v14_wood w
join product_options o on o.product_id = w.product_id and o.kind = 'WOOD' and o.default_material_id = w.material_id;

insert into migration_notes (migration, entity_type, entity_id, note)
select 'V14', 'PRODUCT', w.product_id, 'Producto ' || p.base_code || ': la madera «' || w.material_name
       || '» pasó a la opción personalizable de madera como predeterminada' || case when w.cost_basis = 'PER_PRODUCT'
       then ' (importe por mueble ' || coalesce('$' || round(w.product_cost, 2), 'PENDIENTE') || ')' else '' end
       || '. Agrega las maderas compatibles y su importe cuando Barbaro entregue las reglas.'
from v14_wood w join products p on p.id = w.product_id;

-- Los renglones migrados dejan la composición fija (la información queda en las tablas nuevas y en estas notas).
delete from product_materials where id in (select id from v14_rows);

-- ---------------------------------------------------------------------
-- 9. Archivos: huella del contenido para evitar cargas duplicadas
-- ---------------------------------------------------------------------
alter table stored_files add column content_hash varchar(64);
create index ix_files_hash on stored_files (purpose, content_hash) where content_hash is not null;
