-- =====================================================================
-- V4: Clientes y proveedores
-- =====================================================================

create table customers (
    id           bigserial primary key,
    first_name   varchar(100) not null,
    last_name    varchar(100),
    trade_name   varchar(150),
    legal_name   varchar(200),
    phone        varchar(40),
    whatsapp     varchar(40),
    email        varchar(180),
    address      varchar(300),
    city         varchar(100),
    state        varchar(100),
    postal_code  varchar(10),
    rfc          varchar(13),
    tax_regime   varchar(150),
    tax_notes    varchar(500),
    notes        varchar(2000),
    active       boolean      not null default true,
    created_by   bigint references users (id),
    created_at   timestamptz  not null default now(),
    updated_at   timestamptz  not null default now(),
    version      bigint       not null default 0,
    constraint ck_customers_rfc check (rfc is null or rfc ~ '^[A-ZÑ&]{3,4}[0-9]{6}[A-Z0-9]{3}$')
);
create index ix_customers_email on customers (lower(email));
create index ix_customers_phone on customers (phone);
create index ix_customers_name on customers (lower(first_name), lower(last_name));

create table suppliers (
    id             bigserial primary key,
    trade_name     varchar(150) not null,
    legal_name     varchar(200),
    contact_name   varchar(150),
    phone          varchar(40),
    email          varchar(180),
    address        varchar(300),
    specialties    varchar(300),
    payment_terms  varchar(500),
    lead_time_days integer,
    notes          varchar(2000),
    active         boolean      not null default true,
    created_at     timestamptz  not null default now(),
    updated_at     timestamptz  not null default now(),
    version        bigint       not null default 0,
    constraint ck_suppliers_lead check (lead_time_days is null or lead_time_days >= 0)
);
create index ix_suppliers_name on suppliers (lower(trade_name));

alter table materials add constraint fk_materials_supplier foreign key (supplier_id) references suppliers (id);

create table supplier_products (
    supplier_id    bigint not null references suppliers (id) on delete cascade,
    product_id     bigint not null references products (id) on delete cascade,
    cost           numeric(14,4),
    lead_time_days integer,
    notes          varchar(300),
    primary key (supplier_id, product_id),
    constraint ck_supplier_products_cost check (cost is null or cost >= 0)
);
create index ix_supplier_products_product on supplier_products (product_id);

create table supplier_materials (
    supplier_id bigint not null references suppliers (id) on delete cascade,
    material_id bigint not null references materials (id) on delete cascade,
    cost        numeric(14,4),
    notes       varchar(300),
    primary key (supplier_id, material_id),
    constraint ck_supplier_materials_cost check (cost is null or cost >= 0)
);
create index ix_supplier_materials_material on supplier_materials (material_id);
