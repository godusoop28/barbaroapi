-- =====================================================================
-- V2: Archivos y catálogo (categorías, materiales, productos, atributos)
-- =====================================================================

create table stored_files (
    id              bigserial primary key,
    purpose         varchar(30)  not null,
    visibility      varchar(10)  not null,
    storage         varchar(20)  not null,
    storage_key     varchar(300) not null,
    public_url      varchar(600),
    original_name   varchar(255) not null,
    content_type    varchar(100) not null,
    size_bytes      bigint       not null,
    width           integer,
    height          integer,
    linked          boolean      not null default false,
    created_by      bigint references users (id),
    created_at      timestamptz  not null default now(),
    constraint ck_files_purpose check (purpose in ('PRODUCT_IMAGE','CATEGORY_IMAGE','MATERIAL_IMAGE','OPTION_IMAGE','LOGO','PAYMENT_RECEIPT')),
    constraint ck_files_visibility check (visibility in ('PUBLIC','PRIVATE')),
    constraint ck_files_size check (size_bytes > 0)
);
create index ix_files_orphans on stored_files (linked, created_at);

create table measurement_units (
    code       varchar(10)  primary key,
    name       varchar(60)  not null,
    symbol     varchar(10)  not null,
    active     boolean      not null default true,
    sort_order integer      not null default 0
);
insert into measurement_units (code, name, symbol, sort_order) values
 ('PZA', 'Pieza',          'pza', 1),
 ('ML',  'Metro lineal',   'm',   2),
 ('M2',  'Metro cuadrado', 'm²',  3),
 ('M3',  'Metro cúbico',   'm³',  4),
 ('KG',  'Kilogramo',      'kg',  5),
 ('JGO', 'Juego',          'jgo', 6),
 ('UND', 'Unidad',         'u',   7);

create table categories (
    id                bigserial primary key,
    name              varchar(120) not null,
    code              varchar(10)  not null,
    description       varchar(500),
    image_file_id     bigint references stored_files (id),
    sort_order        integer      not null default 0,
    active            boolean      not null default true,
    next_model_number integer      not null default 1,
    created_at        timestamptz  not null default now(),
    updated_at        timestamptz  not null default now(),
    version           bigint       not null default 0,
    constraint ck_categories_code check (code ~ '^[A-Z0-9]{2,10}$'),
    constraint ck_categories_next check (next_model_number > 0)
);
create unique index ux_categories_code on categories (code);
create unique index ux_categories_name on categories (lower(name));

create table material_types (
    id           bigserial primary key,
    name         varchar(80)  not null,
    code         varchar(10)  not null unique,
    default_unit varchar(10)  references measurement_units (code),
    description  varchar(300),
    sort_order   integer      not null default 0,
    active       boolean      not null default true,
    created_at   timestamptz  not null default now(),
    updated_at   timestamptz  not null default now(),
    version      bigint       not null default 0
);
create unique index ux_material_types_name on material_types (lower(name));

-- Rango comercial (ej. Tela → Estándar / Premium / Piel)
create table material_grades (
    id               bigserial primary key,
    material_type_id bigint      not null references material_types (id),
    name             varchar(80) not null,
    code             varchar(10) not null,
    description      varchar(300),
    sort_order       integer     not null default 0,
    active           boolean     not null default true,
    created_at       timestamptz not null default now(),
    updated_at       timestamptz not null default now(),
    version          bigint      not null default 0,
    constraint ux_material_grades_code unique (material_type_id, code)
);

create table materials (
    id               bigserial primary key,
    code             varchar(20)   not null unique,
    name             varchar(150)  not null,
    material_type_id bigint        not null references material_types (id),
    grade_id         bigint        references material_grades (id),
    description      varchar(500),
    image_file_id    bigint        references stored_files (id),
    color_hex        varchar(7),
    unit_code        varchar(10)   not null references measurement_units (code),
    unit_price       numeric(14,4) not null default 0,
    currency         char(3)       not null default 'MXN',
    supplier_id      bigint,
    active           boolean       not null default true,
    notes            varchar(1000),
    created_at       timestamptz   not null default now(),
    updated_at       timestamptz   not null default now(),
    version          bigint        not null default 0,
    constraint ck_materials_price check (unit_price >= 0),
    constraint ck_materials_color check (color_hex is null or color_hex ~ '^#[0-9A-Fa-f]{6}$')
);
create index ix_materials_type on materials (material_type_id);
create index ix_materials_grade on materials (grade_id);
create index ix_materials_name on materials (lower(name));

create table products (
    id                     bigserial primary key,
    base_code              varchar(40)   not null,
    name                   varchar(150)  not null,
    category_id            bigint        not null references categories (id),
    description            varchar(2000),
    commercial_description varchar(2000),
    active                 boolean       not null default true,
    manufacturing_days     integer,
    internal_notes         varchar(2000),
    dimension_unit         varchar(10)   not null default 'cm',
    length                 numeric(10,2),
    width                  numeric(10,2),
    height                 numeric(10,2),
    depth                  numeric(10,2),
    diameter               numeric(10,2),
    special_dimensions     varchar(500),
    pricing_mode           varchar(20)   not null default 'COST_PLUS',
    base_cost              numeric(14,4),
    fixed_price            numeric(14,2),
    markup_strategy        varchar(20),
    markup_percent         numeric(9,4),
    packaging_cost         numeric(14,4) not null default 0,
    packaging_mode         varchar(20)   not null default 'IN_COST',
    freight_cost           numeric(14,4) not null default 0,
    freight_mode           varchar(20)   not null default 'IN_COST',
    special_cost           numeric(14,4) not null default 0,
    special_cost_notes     varchar(500),
    created_by             bigint references users (id),
    updated_by             bigint references users (id),
    created_at             timestamptz   not null default now(),
    updated_at             timestamptz   not null default now(),
    version                bigint        not null default 0,
    constraint ck_products_pricing_mode check (pricing_mode in ('COST_PLUS','FIXED_PRICE')),
    constraint ck_products_markup_strategy check (markup_strategy is null or markup_strategy in ('MARKUP_ON_COST','MARGIN_ON_SALE')),
    constraint ck_products_markup_pair check ((markup_strategy is null) = (markup_percent is null)),
    constraint ck_products_margin_lt_100 check (markup_strategy is distinct from 'MARGIN_ON_SALE' or markup_percent < 100),
    constraint ck_products_markup_nonneg check (markup_percent is null or markup_percent >= 0),
    constraint ck_products_charge_modes check (packaging_mode in ('IN_COST','SEPARATE_CHARGE','ABSORBED') and freight_mode in ('IN_COST','SEPARATE_CHARGE','ABSORBED')),
    constraint ck_products_amounts check (coalesce(base_cost,0) >= 0 and coalesce(fixed_price,0) >= 0 and packaging_cost >= 0 and freight_cost >= 0 and special_cost >= 0),
    constraint ck_products_days check (manufacturing_days is null or manufacturing_days >= 0)
);
create unique index ux_products_base_code on products (base_code);
create index ix_products_category on products (category_id);
create index ix_products_name on products (lower(name));
create index ix_products_active on products (active);

create table product_images (
    id          bigserial primary key,
    product_id  bigint       not null references products (id) on delete cascade,
    file_id     bigint       not null references stored_files (id),
    sort_order  integer      not null default 0,
    is_main     boolean      not null default false,
    caption     varchar(200),
    created_at  timestamptz  not null default now()
);
create index ix_product_images_product on product_images (product_id);
create unique index ux_product_images_main on product_images (product_id) where is_main;

-- Desglose opcional del costo base (sirve como "base de aplicación" de reglas)
create table product_components (
    id             bigserial primary key,
    product_id     bigint        not null references products (id) on delete cascade,
    component_type varchar(20)   not null,
    name           varchar(120)  not null,
    cost           numeric(14,4) not null,
    sort_order     integer       not null default 0,
    constraint ck_components_type check (component_type in ('WOOD','UPHOLSTERY','LABOR','HARDWARE','STONE','FINISH','OTHER')),
    constraint ck_components_cost check (cost >= 0)
);
create index ix_components_product on product_components (product_id);

create table product_sizes (
    id          bigserial primary key,
    product_id  bigint        not null references products (id) on delete cascade,
    code        varchar(10)   not null,
    name        varchar(80)   not null,
    base_cost   numeric(14,4),
    fixed_price numeric(14,2),
    length      numeric(10,2),
    width       numeric(10,2),
    height      numeric(10,2),
    depth       numeric(10,2),
    diameter    numeric(10,2),
    sort_order  integer       not null default 0,
    active      boolean       not null default true,
    constraint ux_product_sizes_code unique (product_id, code),
    constraint ck_product_sizes_code check (code ~ '^[A-Z0-9]{1,10}$'),
    constraint ck_product_sizes_amounts check (coalesce(base_cost,0) >= 0 and coalesce(fixed_price,0) >= 0)
);

create table attributes (
    id               bigserial primary key,
    name             varchar(80)  not null,
    code             varchar(10)  not null unique,
    description      varchar(300),
    material_type_id bigint references material_types (id),
    affects_price    boolean      not null default true,
    active           boolean      not null default true,
    sort_order       integer      not null default 0,
    created_at       timestamptz  not null default now(),
    updated_at       timestamptz  not null default now(),
    version          bigint       not null default 0
);
create unique index ux_attributes_name on attributes (lower(name));

create table attribute_options (
    id                bigserial primary key,
    attribute_id      bigint       not null references attributes (id),
    code              varchar(10)  not null,
    name              varchar(120) not null,
    material_id       bigint references materials (id),
    material_grade_id bigint references material_grades (id),
    color_hex         varchar(7),
    image_file_id     bigint references stored_files (id),
    sort_order        integer      not null default 0,
    active            boolean      not null default true,
    created_at        timestamptz  not null default now(),
    updated_at        timestamptz  not null default now(),
    version           bigint       not null default 0,
    constraint ux_attribute_options_code unique (attribute_id, code),
    constraint ck_attribute_options_code check (code ~ '^[A-Z0-9]{1,10}$')
);
create index ix_attribute_options_material on attribute_options (material_id);

create table product_attributes (
    id                bigserial primary key,
    product_id        bigint  not null references products (id) on delete cascade,
    attribute_id      bigint  not null references attributes (id),
    required          boolean not null default true,
    default_option_id bigint references attribute_options (id),
    sort_order        integer not null default 0,
    constraint ux_product_attributes unique (product_id, attribute_id)
);

create table product_attribute_options (
    product_attribute_id bigint  not null references product_attributes (id) on delete cascade,
    option_id            bigint  not null references attribute_options (id),
    active               boolean not null default true,
    primary key (product_attribute_id, option_id)
);

-- Consumo de material por producto / tamaño / característica
create table product_material_consumptions (
    id                 bigserial primary key,
    product_id         bigint        not null references products (id) on delete cascade,
    size_id            bigint references product_sizes (id) on delete cascade,
    attribute_id       bigint        not null references attributes (id),
    quantity           numeric(12,4) not null,
    unit_code          varchar(10)   not null references measurement_units (code),
    included_in_base   boolean       not null default false,
    standard_option_id bigint references attribute_options (id),
    notes              varchar(300),
    constraint ck_consumption_qty check (quantity > 0),
    constraint ck_consumption_standard check (not included_in_base or standard_option_id is not null)
);
create unique index ux_consumptions on product_material_consumptions (product_id, coalesce(size_id, 0), attribute_id);

create table variant_constraints (
    id          bigserial primary key,
    product_id  bigint       not null references products (id) on delete cascade,
    option_a_id bigint       not null references attribute_options (id),
    option_b_id bigint references attribute_options (id),
    size_id     bigint references product_sizes (id) on delete cascade,
    reason      varchar(300) not null,
    constraint ck_constraint_pair check (option_b_id is distinct from option_a_id),
    constraint ck_constraint_target check (option_b_id is not null or size_id is not null)
);
create index ix_variant_constraints_product on variant_constraints (product_id);

create table product_variants (
    id            bigserial primary key,
    product_id    bigint       not null references products (id),
    size_id       bigint references product_sizes (id),
    config_key    varchar(500) not null,
    config_code   varchar(120) not null,
    image_file_id bigint references stored_files (id),
    created_at    timestamptz  not null default now(),
    constraint ux_variants_key unique (product_id, config_key)
);
create unique index ux_variants_code on product_variants (config_code);

create table variant_option_values (
    variant_id   bigint not null references product_variants (id) on delete cascade,
    attribute_id bigint not null references attributes (id),
    option_id    bigint not null references attribute_options (id),
    primary key (variant_id, attribute_id)
);
