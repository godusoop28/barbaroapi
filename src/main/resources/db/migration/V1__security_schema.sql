-- =====================================================================
-- V1: Seguridad — usuarios, roles, permisos, tokens
-- =====================================================================

create table users (
    id                    bigserial primary key,
    email                 varchar(180) not null,
    full_name             varchar(150) not null,
    phone                 varchar(40),
    password_hash         varchar(100) not null,
    active                boolean      not null default true,
    token_version         integer      not null default 0,
    failed_attempts       integer      not null default 0,
    locked_until          timestamptz,
    last_login_at         timestamptz,
    must_change_password  boolean      not null default false,
    created_at            timestamptz  not null default now(),
    updated_at            timestamptz  not null default now(),
    version               bigint       not null default 0,
    constraint ck_users_failed_attempts check (failed_attempts >= 0)
);
create unique index ux_users_email on users (lower(email));

create table roles (
    id          bigserial primary key,
    name        varchar(80)  not null,
    description varchar(300),
    system_role boolean      not null default false,
    created_at  timestamptz  not null default now(),
    updated_at  timestamptz  not null default now(),
    version     bigint       not null default 0
);
create unique index ux_roles_name on roles (lower(name));

create table permissions (
    code        varchar(60)  primary key,
    name        varchar(120) not null,
    module      varchar(60)  not null,
    description varchar(300),
    sort_order  integer      not null default 0
);

create table user_roles (
    user_id bigint not null references users (id) on delete cascade,
    role_id bigint not null references roles (id) on delete restrict,
    primary key (user_id, role_id)
);
create index ix_user_roles_role on user_roles (role_id);

create table role_permissions (
    role_id         bigint      not null references roles (id) on delete cascade,
    permission_code varchar(60) not null references permissions (code) on delete cascade,
    primary key (role_id, permission_code)
);

create table refresh_tokens (
    id          bigserial primary key,
    user_id     bigint       not null references users (id) on delete cascade,
    token_hash  varchar(64)  not null unique,
    family_id   uuid         not null,
    expires_at  timestamptz  not null,
    revoked_at  timestamptz,
    replaced_by bigint references refresh_tokens (id),
    user_agent  varchar(300),
    ip_address  varchar(64),
    created_at  timestamptz  not null default now()
);
create index ix_refresh_tokens_user on refresh_tokens (user_id);
create index ix_refresh_tokens_family on refresh_tokens (family_id);

create table password_reset_tokens (
    id         bigserial primary key,
    user_id    bigint      not null references users (id) on delete cascade,
    token_hash varchar(64) not null unique,
    expires_at timestamptz not null,
    used_at    timestamptz,
    created_at timestamptz not null default now()
);
create index ix_password_reset_user on password_reset_tokens (user_id);

-- ---------------------------------------------------------------------
-- Catálogo de permisos
-- ---------------------------------------------------------------------
insert into permissions (code, name, module, sort_order) values
 ('DASHBOARD_VIEW',              'Ver inicio e indicadores',            'General',        1),
 ('USERS_VIEW',                  'Ver usuarios',                        'Usuarios',      10),
 ('USERS_CREATE',                'Crear usuarios',                      'Usuarios',      11),
 ('USERS_UPDATE',                'Editar usuarios',                     'Usuarios',      12),
 ('USERS_DISABLE',               'Desactivar usuarios',                 'Usuarios',      13),
 ('ROLES_MANAGE',                'Administrar roles y permisos',        'Usuarios',      14),
 ('CATEGORIES_MANAGE',           'Administrar categorías',              'Catálogo',      20),
 ('PRODUCTS_VIEW',               'Consultar productos',                 'Catálogo',      21),
 ('PRODUCTS_CREATE',             'Crear productos',                     'Catálogo',      22),
 ('PRODUCTS_UPDATE',             'Editar productos',                    'Catálogo',      23),
 ('PRODUCTS_ARCHIVE',            'Desactivar productos',                'Catálogo',      24),
 ('MATERIALS_MANAGE',            'Administrar materiales',              'Catálogo',      25),
 ('ATTRIBUTES_MANAGE',           'Administrar características',         'Catálogo',      26),
 ('PRICING_VIEW',                'Consultar reglas de precios',         'Precios',       30),
 ('PRICING_MANAGE',              'Administrar reglas de precios',       'Precios',       31),
 ('COSTS_VIEW',                  'Consultar costos internos',           'Precios',       32),
 ('CUSTOMERS_MANAGE',            'Administrar clientes',                'Comercial',     40),
 ('QUOTATIONS_VIEW',             'Consultar cotizaciones',              'Comercial',     41),
 ('QUOTATIONS_CREATE',           'Crear cotizaciones',                  'Comercial',     42),
 ('QUOTATIONS_UPDATE',           'Editar cotizaciones',                 'Comercial',     43),
 ('QUOTATIONS_SEND',             'Emitir y enviar cotizaciones',        'Comercial',     44),
 ('QUOTATIONS_ACCEPT',           'Aceptar cotizaciones y crear pedidos','Comercial',     45),
 ('QUOTATIONS_DISCOUNT',         'Aplicar descuentos',                  'Comercial',     46),
 ('ORDERS_VIEW',                 'Consultar pedidos',                   'Comercial',     47),
 ('ORDERS_MANAGE',               'Administrar pedidos',                 'Comercial',     48),
 ('SUPPLIERS_MANAGE',            'Administrar proveedores',             'Administración',50),
 ('CUSTOMER_PAYMENTS_VIEW',      'Consultar cobros a clientes',         'Pagos',         60),
 ('CUSTOMER_PAYMENTS_REGISTER',  'Registrar cobros a clientes',         'Pagos',         61),
 ('SUPPLIER_PAYMENTS_VIEW',      'Consultar pagos a proveedores',       'Pagos',         62),
 ('SUPPLIER_PAYMENTS_REGISTER',  'Registrar pagos a proveedores',       'Pagos',         63),
 ('PAYMENTS_VOID',               'Anular movimientos de pago',          'Pagos',         64),
 ('PROFITS_VIEW',                'Consultar utilidad estimada',         'Pagos',         65),
 ('SETTINGS_MANAGE',             'Administrar configuración general',   'Configuración', 70),
 ('IMPORTS_MANAGE',              'Importar información desde Excel',    'Configuración', 71),
 ('AUDIT_VIEW',                  'Consultar bitácora de operaciones',   'Configuración', 72);

-- ---------------------------------------------------------------------
-- Roles iniciales (ejemplos configurables)
-- ---------------------------------------------------------------------
insert into roles (name, description, system_role) values
 ('Administrador', 'Acceso completo al sistema', true),
 ('Ventas',        'Productos, clientes y cotizaciones', false),
 ('Operaciones',   'Catálogo, materiales, proveedores y pedidos', false),
 ('Finanzas',      'Costos, cobros, pagos y saldos', false);

insert into role_permissions (role_id, permission_code)
select r.id, p.code from roles r cross join permissions p where r.name = 'Administrador';

insert into role_permissions (role_id, permission_code)
select r.id, p.code from roles r join permissions p on p.code in (
  'DASHBOARD_VIEW','PRODUCTS_VIEW','CUSTOMERS_MANAGE','QUOTATIONS_VIEW','QUOTATIONS_CREATE',
  'QUOTATIONS_UPDATE','QUOTATIONS_SEND','QUOTATIONS_ACCEPT','QUOTATIONS_DISCOUNT','ORDERS_VIEW',
  'CUSTOMER_PAYMENTS_VIEW')
where r.name = 'Ventas';

insert into role_permissions (role_id, permission_code)
select r.id, p.code from roles r join permissions p on p.code in (
  'DASHBOARD_VIEW','CATEGORIES_MANAGE','PRODUCTS_VIEW','PRODUCTS_CREATE','PRODUCTS_UPDATE',
  'PRODUCTS_ARCHIVE','MATERIALS_MANAGE','ATTRIBUTES_MANAGE','PRICING_VIEW','SUPPLIERS_MANAGE',
  'ORDERS_VIEW','ORDERS_MANAGE','QUOTATIONS_VIEW')
where r.name = 'Operaciones';

insert into role_permissions (role_id, permission_code)
select r.id, p.code from roles r join permissions p on p.code in (
  'DASHBOARD_VIEW','PRODUCTS_VIEW','PRICING_VIEW','COSTS_VIEW','QUOTATIONS_VIEW','ORDERS_VIEW',
  'CUSTOMER_PAYMENTS_VIEW','CUSTOMER_PAYMENTS_REGISTER','SUPPLIER_PAYMENTS_VIEW',
  'SUPPLIER_PAYMENTS_REGISTER','PROFITS_VIEW')
where r.name = 'Finanzas';
