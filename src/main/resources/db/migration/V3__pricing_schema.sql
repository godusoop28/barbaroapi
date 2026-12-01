-- =====================================================================
-- V3: Motor de precios — reglas configurables y precios especiales
-- =====================================================================

create table pricing_rules (
    id             bigserial primary key,
    name           varchar(150)  not null,
    description    varchar(500),
    -- ¿A qué se aplica? Una opción concreta, un material o un rango comercial
    target_type    varchar(20)   not null,
    option_id      bigint references attribute_options (id),
    material_id    bigint references materials (id),
    grade_id       bigint references material_grades (id),
    -- Alcance: global, por producto o por producto + tamaño
    product_id     bigint references products (id) on delete cascade,
    size_id        bigint references product_sizes (id) on delete cascade,
    rule_type      varchar(30)   not null,
    base_type      varchar(30)   not null,
    component_type varchar(20),
    value          numeric(16,6) not null default 0,
    unit_code      varchar(10) references measurement_units (code),
    priority       integer       not null default 100,
    stackable      boolean       not null default false,
    active         boolean       not null default true,
    created_by     bigint references users (id),
    updated_by     bigint references users (id),
    created_at     timestamptz   not null default now(),
    updated_at     timestamptz   not null default now(),
    version        bigint        not null default 0,
    constraint ck_rules_target_type check (target_type in ('OPTION','MATERIAL','GRADE')),
    constraint ck_rules_target check (
        (target_type = 'OPTION'   and option_id is not null and material_id is null and grade_id is null) or
        (target_type = 'MATERIAL' and material_id is not null and option_id is null and grade_id is null) or
        (target_type = 'GRADE'    and grade_id is not null and option_id is null and material_id is null)),
    constraint ck_rules_size_needs_product check (size_id is null or product_id is not null),
    constraint ck_rules_type check (rule_type in (
        'PERCENTAGE','FIXED_AMOUNT','PER_UNIT','PERCENT_OF_UNIT_PRICE',
        'MATERIAL_SUBSTITUTION','REPLACE_COMPONENT','NO_CHANGE')),
    constraint ck_rules_base check (base_type in ('BASE_COST','COMPONENT','MATERIAL_UNIT_PRICE','CONSUMED_QUANTITY','NONE')),
    constraint ck_rules_component check (component_type is null or component_type in ('WOOD','UPHOLSTERY','LABOR','HARDWARE','STONE','FINISH','OTHER')),
    constraint ck_rules_component_required check ((base_type = 'COMPONENT') = (component_type is not null)),
    constraint ck_rules_value check (value >= 0)
);
create index ix_rules_option on pricing_rules (option_id) where active;
create index ix_rules_material on pricing_rules (material_id) where active;
create index ix_rules_grade on pricing_rules (grade_id) where active;
create index ix_rules_product on pricing_rules (product_id);

-- Precio especial para una configuración exacta (excepción autorizada)
create table product_pricing_overrides (
    id          bigserial primary key,
    product_id  bigint        not null references products (id) on delete cascade,
    config_key  varchar(500)  not null,
    config_code varchar(120)  not null,
    price_type  varchar(20)   not null,
    amount      numeric(14,4) not null,
    reason      varchar(300)  not null,
    active      boolean       not null default true,
    created_by  bigint references users (id),
    created_at  timestamptz   not null default now(),
    updated_at  timestamptz   not null default now(),
    version     bigint        not null default 0,
    constraint ck_overrides_type check (price_type in ('SALE_PRICE','COST')),
    constraint ck_overrides_amount check (amount >= 0)
);
create unique index ux_overrides_active on product_pricing_overrides (product_id, config_key, price_type) where active;
