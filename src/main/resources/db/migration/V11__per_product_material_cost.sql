-- =====================================================================
-- V11 · Costo por mueble (lo da el carpintero)
-- La madera y la carpintería no se cotizan por cantidad × precio unitario: el carpintero da un precio
-- por cada mueble, distinto según el modelo. Se guarda en la composición de cada producto.
-- Sólo agrega columnas; no modifica precios ni cantidades existentes.
-- =====================================================================

alter table material_types add column cost_basis varchar(12) not null default 'PER_UNIT';
alter table material_types add constraint ck_material_types_cost_basis check (cost_basis in ('PER_UNIT','PER_PRODUCT'));
update material_types set cost_basis = 'PER_PRODUCT' where lower(name) in ('madera', 'carpintería');

alter table product_materials add column cost_basis varchar(12) not null default 'PER_UNIT';
alter table product_materials add column product_cost numeric(14,4);
alter table product_materials alter column quantity drop not null;
alter table product_materials drop constraint ck_product_materials_qty;
alter table product_materials add constraint ck_product_materials_cost_basis check (cost_basis in ('PER_UNIT','PER_PRODUCT'));
alter table product_materials add constraint ck_product_materials_qty
    check (cost_basis = 'PER_PRODUCT' or quantity > 0);
alter table product_materials add constraint ck_product_materials_product_cost
    check (product_cost is null or product_cost >= 0);

comment on column product_materials.product_cost is
    'Precio que da el carpintero por este mueble (cost_basis = PER_PRODUCT). NULL = pendiente; nunca se calcula por pieza.';

-- Composiciones existentes con madera/carpintería capturadas por cantidad: se conservan tal cual y se deja nota
insert into migration_notes (migration, entity_type, entity_id, note)
select 'V11', 'PRODUCT', pm.product_id,
       'El material «' || m.name || '» se registró por cantidad. La madera y la carpintería ahora llevan el precio del carpintero por mueble: revisa la composición.'
from product_materials pm
join materials m on m.id = pm.material_id
join material_types t on t.id = m.material_type_id
where t.cost_basis = 'PER_PRODUCT';
