-- =====================================================================
-- V6: Pedidos, asignación a proveedores, cobros y pagos
-- =====================================================================

create table orders (
    id                  bigserial primary key,
    folio               varchar(30)   not null unique,
    quotation_id        bigint        not null references quotations (id),
    customer_id         bigint        not null references customers (id),
    customer_name       varchar(250)  not null,
    customer_phone      varchar(40),
    customer_email      varchar(180),
    status              varchar(30)   not null default 'PENDING_CONFIRMATION',
    financial_status    varchar(30)   not null default 'NO_PAYMENTS',
    estimated_delivery  date,
    delivery_address    varchar(400),
    notes               varchar(2000),
    currency            char(3)       not null default 'MXN',
    subtotal            numeric(14,2) not null,
    tax_amount          numeric(14,2) not null,
    total               numeric(14,2) not null,
    advance_required    numeric(14,2) not null,
    total_paid          numeric(14,2) not null default 0,
    balance             numeric(14,2) not null,
    estimated_cost      numeric(14,2) not null default 0,
    confirmed_at        timestamptz,
    delivered_at        timestamptz,
    cancelled_at        timestamptz,
    cancel_reason       varchar(500),
    created_by          bigint references users (id),
    created_at          timestamptz   not null default now(),
    updated_at          timestamptz   not null default now(),
    version             bigint        not null default 0,
    -- Una cotización sólo puede convertirse una vez
    constraint ux_orders_quotation unique (quotation_id),
    constraint ck_orders_status check (status in ('PENDING_CONFIRMATION','CONFIRMED','IN_PRODUCTION','READY_FOR_DELIVERY','DELIVERED','CANCELLED')),
    constraint ck_orders_financial check (financial_status in ('NO_PAYMENTS','PARTIAL_ADVANCE','ADVANCE_COVERED','PARTIAL_PAYMENT','PAID','CREDIT_BALANCE')),
    constraint ck_orders_amounts check (subtotal >= 0 and tax_amount >= 0 and total >= 0 and advance_required >= 0 and total_paid >= 0 and estimated_cost >= 0)
);
create index ix_orders_customer on orders (customer_id);
create index ix_orders_status on orders (status);
create index ix_orders_financial on orders (financial_status);
create index ix_orders_created on orders (created_at);

create table order_items (
    id                bigserial primary key,
    order_id          bigint        not null references orders (id) on delete cascade,
    quotation_item_id bigint references quotation_items (id),
    sort_order        integer       not null default 0,
    product_id        bigint        not null references products (id),
    product_name      varchar(150)  not null,
    base_code         varchar(40)   not null,
    config_code       varchar(120)  not null,
    description       varchar(2000),
    options_text      varchar(1000),
    dimensions_text   varchar(300),
    image_url         varchar(600),
    quantity          integer       not null,
    unit_price        numeric(14,2) not null,
    net_amount        numeric(14,2) not null,
    unit_cost         numeric(14,4),
    constraint ck_order_items_qty check (quantity > 0)
);
create index ix_order_items_order on order_items (order_id);

create table order_suppliers (
    id                 bigserial primary key,
    order_id           bigint        not null references orders (id),
    supplier_id        bigint        not null references suppliers (id),
    description        varchar(1000) not null,
    agreed_cost        numeric(14,2) not null,
    advance_required   numeric(14,2) not null default 0,
    total_paid         numeric(14,2) not null default 0,
    balance            numeric(14,2) not null,
    estimated_delivery date,
    conditions         varchar(1000),
    status             varchar(20)   not null default 'PENDING',
    created_by         bigint references users (id),
    created_at         timestamptz   not null default now(),
    updated_at         timestamptz   not null default now(),
    version            bigint        not null default 0,
    constraint ck_order_suppliers_status check (status in ('PENDING','IN_PROGRESS','DELIVERED','CANCELLED')),
    constraint ck_order_suppliers_amounts check (agreed_cost > 0 and advance_required >= 0 and advance_required <= agreed_cost and total_paid >= 0 and total_paid <= agreed_cost)
);
create index ix_order_suppliers_order on order_suppliers (order_id);
create index ix_order_suppliers_supplier on order_suppliers (supplier_id);

create table order_supplier_items (
    order_supplier_id bigint not null references order_suppliers (id) on delete cascade,
    order_item_id     bigint not null references order_items (id) on delete cascade,
    primary key (order_supplier_id, order_item_id)
);

create table customer_payments (
    id              bigserial primary key,
    folio           varchar(30)   not null unique,
    order_id        bigint        not null references orders (id),
    customer_id     bigint        not null references customers (id),
    payment_date    date          not null,
    amount          numeric(14,2) not null,
    currency        char(3)       not null default 'MXN',
    method          varchar(20)   not null,
    kind            varchar(20)   not null,
    reference       varchar(120),
    attachment_id   bigint references stored_files (id),
    notes           varchar(1000),
    status          varchar(10)   not null default 'VALID',
    void_reason     varchar(500),
    voided_by       bigint references users (id),
    voided_at       timestamptz,
    idempotency_key varchar(64)   unique,
    created_by      bigint        not null references users (id),
    created_at      timestamptz   not null default now(),
    version         bigint        not null default 0,
    constraint ck_cpay_amount check (amount > 0),
    constraint ck_cpay_method check (method in ('TRANSFER','CASH','CARD','CHECK','OTHER')),
    constraint ck_cpay_kind check (kind in ('ADVANCE','PARTIAL','SETTLEMENT')),
    constraint ck_cpay_status check (status in ('VALID','VOIDED')),
    constraint ck_cpay_void check (status = 'VALID' or (void_reason is not null and voided_at is not null))
);
create index ix_cpay_order on customer_payments (order_id);
create index ix_cpay_customer on customer_payments (customer_id);
create index ix_cpay_date on customer_payments (payment_date);

create table supplier_payments (
    id                bigserial primary key,
    folio             varchar(30)   not null unique,
    order_supplier_id bigint        not null references order_suppliers (id),
    order_id          bigint        not null references orders (id),
    supplier_id       bigint        not null references suppliers (id),
    payment_date      date          not null,
    amount            numeric(14,2) not null,
    currency          char(3)       not null default 'MXN',
    method            varchar(20)   not null,
    kind              varchar(20)   not null,
    reference         varchar(120),
    attachment_id     bigint references stored_files (id),
    notes             varchar(1000),
    status            varchar(10)   not null default 'VALID',
    void_reason       varchar(500),
    voided_by         bigint references users (id),
    voided_at         timestamptz,
    idempotency_key   varchar(64)   unique,
    created_by        bigint        not null references users (id),
    created_at        timestamptz   not null default now(),
    version           bigint        not null default 0,
    constraint ck_spay_amount check (amount > 0),
    constraint ck_spay_method check (method in ('TRANSFER','CASH','CARD','CHECK','OTHER')),
    constraint ck_spay_kind check (kind in ('ADVANCE','PARTIAL','SETTLEMENT')),
    constraint ck_spay_status check (status in ('VALID','VOIDED')),
    constraint ck_spay_void check (status = 'VALID' or (void_reason is not null and voided_at is not null))
);
create index ix_spay_assignment on supplier_payments (order_supplier_id);
create index ix_spay_order on supplier_payments (order_id);
create index ix_spay_supplier on supplier_payments (supplier_id);
create index ix_spay_date on supplier_payments (payment_date);
