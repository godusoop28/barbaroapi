-- =====================================================================
-- V5: Folios y cotizaciones (con snapshots históricos)
-- =====================================================================

create table document_sequences (
    code       varchar(30) primary key,
    prefix     varchar(10) not null,
    next_value bigint      not null default 1,
    padding    integer     not null default 4,
    constraint ck_sequences_next check (next_value > 0),
    constraint ck_sequences_padding check (padding between 1 and 10)
);
insert into document_sequences (code, prefix, next_value, padding) values
 ('QUOTATION',        'BAR', 1, 4),
 ('ORDER',            'PED', 1, 4),
 ('CUSTOMER_PAYMENT', 'COB', 1, 5),
 ('SUPPLIER_PAYMENT', 'PAG', 1, 5);

create table quotations (
    id                      bigserial primary key,
    folio                   varchar(30)   not null unique,
    root_id                 bigint references quotations (id),
    revision_of_id          bigint references quotations (id),
    revision_number         integer       not null default 0,
    customer_id             bigint        not null references customers (id),
    customer_name           varchar(250)  not null,
    customer_phone          varchar(40),
    customer_email          varchar(180),
    status                  varchar(20)   not null default 'DRAFT',
    quote_date              date          not null,
    valid_until             date          not null,
    responsible_id          bigint        not null references users (id),
    responsible_name        varchar(150)  not null,
    delivery_address        varchar(400),
    notes                   varchar(2000),
    terms_snapshot          text,
    currency                char(3)       not null default 'MXN',
    tax_rate                numeric(7,4)  not null,
    advance_percent         numeric(7,4)  not null,
    general_discount_type   varchar(10),
    general_discount_value  numeric(14,4) not null default 0,
    freight_amount          numeric(14,2) not null default 0,
    packaging_amount        numeric(14,2) not null default 0,
    products_subtotal       numeric(14,2) not null default 0,
    line_discounts_total    numeric(14,2) not null default 0,
    general_discount_amount numeric(14,2) not null default 0,
    tax_base                numeric(14,2) not null default 0,
    tax_amount              numeric(14,2) not null default 0,
    total                   numeric(14,2) not null default 0,
    advance_required        numeric(14,2) not null default 0,
    balance_after_advance   numeric(14,2) not null default 0,
    total_cost              numeric(14,2) not null default 0,
    issued_at               timestamptz,
    sent_at                 timestamptz,
    accepted_at             timestamptz,
    rejected_at             timestamptz,
    cancelled_at            timestamptz,
    status_reason           varchar(500),
    created_by              bigint references users (id),
    created_at              timestamptz   not null default now(),
    updated_at              timestamptz   not null default now(),
    version                 bigint        not null default 0,
    constraint ck_quotations_status check (status in ('DRAFT','ISSUED','SENT','ACCEPTED','REJECTED','EXPIRED','CONVERTED','CANCELLED')),
    constraint ck_quotations_discount_type check (general_discount_type is null or general_discount_type in ('PERCENT','AMOUNT')),
    constraint ck_quotations_amounts check (
        general_discount_value >= 0 and freight_amount >= 0 and packaging_amount >= 0 and products_subtotal >= 0 and
        line_discounts_total >= 0 and general_discount_amount >= 0 and tax_base >= 0 and tax_amount >= 0 and total >= 0 and
        advance_required >= 0 and balance_after_advance >= 0 and total_cost >= 0),
    constraint ck_quotations_rates check (tax_rate >= 0 and tax_rate < 100 and advance_percent >= 0 and advance_percent <= 100),
    constraint ck_quotations_dates check (valid_until >= quote_date)
);
create index ix_quotations_customer on quotations (customer_id);
create index ix_quotations_status on quotations (status);
create index ix_quotations_date on quotations (quote_date);
create index ix_quotations_root on quotations (root_id);

create table quotation_items (
    id                 bigserial primary key,
    quotation_id       bigint        not null references quotations (id) on delete cascade,
    sort_order         integer       not null default 0,
    product_id         bigint        not null references products (id),
    variant_id         bigint references product_variants (id),
    size_id            bigint references product_sizes (id),
    product_name       varchar(150)  not null,
    category_name      varchar(120)  not null,
    base_code          varchar(40)   not null,
    config_code        varchar(120)  not null,
    image_file_id      bigint references stored_files (id),
    image_url          varchar(600),
    description        varchar(2000),
    dimensions_text    varchar(300),
    size_name          varchar(80),
    quantity           integer       not null,
    unit_price         numeric(14,2) not null,
    discount_type      varchar(10),
    discount_value     numeric(14,4) not null default 0,
    discount_amount    numeric(14,2) not null default 0,
    gross_amount       numeric(14,2) not null,
    net_amount         numeric(14,2) not null,
    separate_freight   numeric(14,2) not null default 0,
    separate_packaging numeric(14,2) not null default 0,
    -- Datos internos (protegidos por permisos al responder)
    unit_cost          numeric(14,4),
    total_cost         numeric(14,2),
    pricing_snapshot   text,
    constraint ck_items_qty check (quantity > 0),
    constraint ck_items_discount_type check (discount_type is null or discount_type in ('PERCENT','AMOUNT')),
    constraint ck_items_amounts check (unit_price >= 0 and discount_value >= 0 and discount_amount >= 0 and gross_amount >= 0 and net_amount >= 0
        and separate_freight >= 0 and separate_packaging >= 0 and discount_amount <= gross_amount)
);
create index ix_quotation_items_quotation on quotation_items (quotation_id);
create index ix_quotation_items_product on quotation_items (product_id);

create table quotation_item_options (
    id             bigserial primary key,
    item_id        bigint       not null references quotation_items (id) on delete cascade,
    attribute_id   bigint references attributes (id),
    option_id      bigint references attribute_options (id),
    attribute_name varchar(80)  not null,
    option_name    varchar(120) not null,
    option_code    varchar(10)  not null,
    sort_order     integer      not null default 0
);
create index ix_quotation_item_options_item on quotation_item_options (item_id);
