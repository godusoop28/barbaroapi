-- =====================================================================
-- V10: Referencias del catálogo publicado (carga inicial de datos reales)
--   Estructuras SEPARADAS del motor de precios operativo:
--   * catalog_product_sources: trazabilidad de cada producto con su ficha del PDF.
--   * catalog_price_references: precios comerciales publicados (sin IVA) como referencia
--     histórica. NUNCA se usan como costo, precio fijo ni regla comercial.
--   * catalog_product_materials: materiales MENCIONADOS en la ficha (no es la composición de
--     fabricación: no tiene cantidades; las alternativas se agrupan y no se suman).
--   * catalog_material_sources: trazabilidad de materiales y unidad pendiente de confirmar.
--   * catalog_seed_runs: bitácora de ejecuciones del script de carga.
-- Sólo crea tablas nuevas: no modifica ni elimina datos existentes.
-- =====================================================================

create table catalog_product_sources (
    id                    bigserial primary key,
    product_id            bigint        not null references products (id) on delete cascade,
    source_document       varchar(200)  not null,
    source_page           integer,
    original_catalog_code varchar(120),
    presentation_label    varchar(150),
    original_text         varchar(2000),
    upholstery            varchar(200),
    notes                 varchar(2000),
    flags                 varchar(4000),
    pending               varchar(1000),
    image_note            varchar(300),
    seed_batch            integer,
    created_at            timestamptz   not null default now(),
    constraint ux_catalog_product_sources unique (product_id, source_document)
);

create table catalog_price_references (
    id                    bigserial primary key,
    product_id            bigint        not null references products (id) on delete cascade,
    source_document       varchar(200)  not null,
    source_page           integer,
    original_catalog_code varchar(120),
    presentation_label    varchar(150),
    material_condition    varchar(150),
    reference_price_mxn   numeric(14,2),
    original_text         varchar(300)  not null,
    tax_included          boolean       not null default false,
    verification_status   varchar(30)   not null,
    source_notes          varchar(1000),
    created_at            timestamptz   not null default now(),
    constraint ck_catalog_price_status check (verification_status in ('EXTRACTED','VERIFIED','PENDING_CONFIRMATION','CONFIRMED_BY_BARBARO')),
    constraint ck_catalog_price_value check (reference_price_mxn is null or reference_price_mxn > 0),
    constraint ck_catalog_price_pending check (reference_price_mxn is not null or verification_status = 'PENDING_CONFIRMATION')
);
create unique index ux_catalog_price_references
    on catalog_price_references (product_id, source_document, coalesce(source_page, 0), coalesce(material_condition, ''));

create table catalog_product_materials (
    id                bigserial primary key,
    product_id        bigint       not null references products (id) on delete cascade,
    material_id       bigint       not null references materials (id),
    role              varchar(60),
    alternative_group varchar(40),
    source_page       integer,
    created_at        timestamptz  not null default now(),
    constraint ux_catalog_product_materials unique (product_id, material_id)
);
create index ix_catalog_product_materials_material on catalog_product_materials (material_id);

create table catalog_material_sources (
    id                     bigserial primary key,
    material_id            bigint        not null references materials (id) on delete cascade,
    source_document        varchar(200)  not null,
    source_page            integer,
    original_label         varchar(150),
    unit_confirmed         boolean       not null default false,
    classification_pending boolean       not null default false,
    source_notes           varchar(1000),
    created_at             timestamptz   not null default now(),
    constraint ux_catalog_material_sources unique (material_id, source_document)
);

create table catalog_seed_runs (
    id          bigserial primary key,
    started_at  timestamptz   not null default now(),
    finished_at timestamptz,
    dry_run     boolean       not null,
    batch       varchar(20)   not null,
    status      varchar(20)   not null,
    summary     text
);
