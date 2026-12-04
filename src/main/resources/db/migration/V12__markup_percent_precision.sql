-- V12: más decimales en el porcentaje de ganancia por producto.
-- Con 4 decimales no siempre se puede reproducir al centavo un precio de lista (p. ej. $29,800.00 sobre un
-- costo de $19,200.00 da $29,799.99). Con 8 decimales el precio calculado coincide con el precio publicado.
-- Sólo amplía la columna: los valores existentes no cambian.
alter table products alter column markup_percent type numeric(14,8);
