-- =====================================================================
-- V7: Configuración general, condiciones comerciales, auditoría, importaciones
-- =====================================================================

create table company_settings (
    id                         smallint primary key default 1,
    trade_name                 varchar(150)  not null default 'BÁRBARO Interiorismo',
    legal_name                 varchar(200),
    phone                      varchar(40),
    email                      varchar(180),
    address                    varchar(400),
    rfc                        varchar(13),
    tax_info                   varchar(500),
    website                    varchar(200),
    logo_file_id               bigint references stored_files (id),
    currency                   char(3)       not null default 'MXN',
    tax_rate                   numeric(7,4)  not null default 16,
    -- Estrategia comercial global. NULL = pendiente de definir por BÁRBARO:
    -- mientras sea NULL no se podrán calcular precios de productos "a partir del costo".
    markup_strategy            varchar(20),
    markup_percent             numeric(9,4),
    max_discount_percent       numeric(7,4)  not null default 10,
    quotation_validity_days    integer       not null default 15,
    advance_percent            numeric(7,4)  not null default 60,
    default_manufacturing_days integer,
    allow_customer_credit      boolean       not null default false,
    freight_taxable            boolean       not null default true,
    quotation_footer_note      varchar(500),
    timezone                   varchar(50)   not null default 'America/Mexico_City',
    updated_by                 bigint references users (id),
    updated_at                 timestamptz   not null default now(),
    version                    bigint        not null default 0,
    constraint ck_settings_singleton check (id = 1),
    constraint ck_settings_markup_strategy check (markup_strategy is null or markup_strategy in ('MARKUP_ON_COST','MARGIN_ON_SALE')),
    constraint ck_settings_markup_pair check ((markup_strategy is null) = (markup_percent is null)),
    constraint ck_settings_margin check (markup_strategy is distinct from 'MARGIN_ON_SALE' or markup_percent < 100),
    constraint ck_settings_rates check (tax_rate >= 0 and tax_rate < 100 and max_discount_percent >= 0 and max_discount_percent <= 100
        and advance_percent >= 0 and advance_percent <= 100 and quotation_validity_days between 1 and 365)
);
insert into company_settings (id) values (1);

create table commercial_terms (
    id         bigserial primary key,
    title      varchar(120)  not null,
    body       varchar(3000) not null,
    sort_order integer       not null default 0,
    active     boolean       not null default true,
    created_at timestamptz   not null default now(),
    updated_at timestamptz   not null default now(),
    version    bigint        not null default 0
);

-- Textos iniciales PENDIENTES DE VALIDACIÓN por BÁRBARO (editables en Configuración)
insert into commercial_terms (title, body, sort_order) values
 ('Tiempo de entrega', 'Tiempo de fabricación aproximado de 6 a 8 semanas a partir de la confirmación del anticipo. [Pendiente de validar por BÁRBARO]', 1),
 ('Anticipo y liquidación', 'Para iniciar la fabricación se requiere un anticipo del 60% del total. El saldo se liquida antes de la entrega. [Pendiente de validar por BÁRBARO]', 2),
 ('Garantía', 'Texto de garantía pendiente de proporcionar por BÁRBARO.', 3),
 ('Naturaleza de la madera', 'La madera es un material natural; las vetas, tonos y pequeñas variaciones son características propias y no se consideran defectos. [Pendiente de validar por BÁRBARO]', 4),
 ('Cambios en dimensiones y acabados', 'Cualquier cambio en dimensiones, materiales o acabados puede modificar el precio y el tiempo de entrega. [Pendiente de validar por BÁRBARO]', 5),
 ('Condiciones de entrega', 'Condiciones de entrega pendientes de proporcionar por BÁRBARO.', 6);

create table audit_logs (
    id          bigserial primary key,
    user_id     bigint references users (id),
    user_email  varchar(180),
    action      varchar(60)  not null,
    entity_type varchar(60)  not null,
    entity_id   varchar(60),
    description varchar(1000) not null,
    before_data text,
    after_data  text,
    ip_address  varchar(64),
    created_at  timestamptz  not null default now()
);
create index ix_audit_created on audit_logs (created_at desc);
create index ix_audit_entity on audit_logs (entity_type, entity_id);
create index ix_audit_user on audit_logs (user_id);

create table import_jobs (
    id            bigserial primary key,
    import_type   varchar(20)  not null,
    file_name     varchar(255) not null,
    status        varchar(20)  not null,
    update_mode   varchar(20)  not null default 'CREATE_ONLY',
    total_rows    integer      not null default 0,
    new_rows      integer      not null default 0,
    update_rows   integer      not null default 0,
    error_rows    integer      not null default 0,
    created_count integer      not null default 0,
    updated_count integer      not null default 0,
    skipped_count integer      not null default 0,
    payload       text,
    created_by    bigint references users (id),
    created_at    timestamptz  not null default now(),
    confirmed_at  timestamptz,
    constraint ck_import_type check (import_type in ('PRODUCTS','CATEGORIES','MATERIALS','CUSTOMERS','SUPPLIERS')),
    constraint ck_import_status check (status in ('PREVIEW','COMPLETED','FAILED','EXPIRED')),
    constraint ck_import_mode check (update_mode in ('CREATE_ONLY','CREATE_AND_UPDATE'))
);

create table import_errors (
    id          bigserial primary key,
    job_id      bigint       not null references import_jobs (id) on delete cascade,
    row_number  integer      not null,
    column_name varchar(80),
    message     varchar(500) not null
);
create index ix_import_errors_job on import_errors (job_id);
