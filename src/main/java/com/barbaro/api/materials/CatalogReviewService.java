package com.barbaro.api.materials;

import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/**
 * Reportes de revisión (sólo lectura; nunca borran ni reclasifican):
 * <ul>
 *   <li>Materiales: notas de migración (telas con clasificación pendiente, unidades en conflicto, nombres ambiguos,
 *       proveedores por confirmar), resumen por tipo con tarifa general y materiales sin precio.</li>
 *   <li>Productos: posibles duplicados por combinación de materiales (mismo prefijo de código, categoría y medidas).</li>
 * </ul>
 */
@Service
public class CatalogReviewService {
    private final JdbcTemplate jdbc;

    public CatalogReviewService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Note(Long id, String migration, String entityType, Long entityId, String note, Instant createdAt) {}

    public record TypeSummary(Long typeId, String typeName, String code, boolean bulkPricing, BigDecimal standardPrice, String defaultUnit,
                              long total, long atStandardPrice, long pendingPrice, long pendingClassification) {}

    public record PendingMaterial(Long id, String name, String typeName, String unitCode, String reason) {}

    public record MaterialReview(List<TypeSummary> types, List<Note> notes, List<PendingMaterial> pending, long pendingTotal) {}

    @Transactional(readOnly = true)
    public MaterialReview materials() {
        CurrentUser.require(Perms.MATERIALS_MANAGE);
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW) || CurrentUser.has(Perms.PRICING_MANAGE);
        List<TypeSummary> types = jdbc.query("""
                select t.id, t.name, t.code, t.bulk_pricing, t.standard_price, t.default_unit,
                       count(m.id),
                       count(m.id) filter (where t.standard_price is not null and m.unit_price = t.standard_price),
                       count(m.id) filter (where m.unit_price is null and t.cost_basis = 'PER_UNIT'),
                       count(m.id) filter (where exists (select 1 from catalog_material_sources s where s.material_id = m.id and s.classification_pending))
                from material_types t left join materials m on m.material_type_id = t.id
                group by t.id order by t.sort_order, t.name
                """, (rs, i) -> new TypeSummary(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBoolean(4),
                costs ? rs.getBigDecimal(5) : null, rs.getString(6), rs.getLong(7), rs.getLong(8), rs.getLong(9), rs.getLong(10)));
        List<Note> notes = jdbc.query("""
                select id, migration, entity_type, entity_id, note, created_at from migration_notes
                where migration in ('V9', 'V10', 'V11', 'V12', 'V13', 'V14') order by id desc limit 500
                """, (rs, i) -> new Note(rs.getLong(1), rs.getString(2), rs.getString(3), (Long) rs.getObject(4), rs.getString(5),
                rs.getTimestamp(6).toInstant()));
        List<PendingMaterial> pending = jdbc.query("""
                select m.id, m.name, t.name, m.unit_code,
                       case when exists (select 1 from catalog_material_sources s where s.material_id = m.id and s.classification_pending)
                            then 'Clasificación pendiente' else 'Precio pendiente' end
                from materials m join material_types t on t.id = m.material_type_id
                where m.active and (
                      (m.unit_price is null and t.cost_basis = 'PER_UNIT')
                   or exists (select 1 from catalog_material_sources s where s.material_id = m.id and s.classification_pending))
                order by t.sort_order, t.name, m.name limit 300
                """, (rs, i) -> new PendingMaterial(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)));
        Long total = jdbc.queryForObject("""
                select count(*) from materials m join material_types t on t.id = m.material_type_id
                where m.active and ((m.unit_price is null and t.cost_basis = 'PER_UNIT')
                   or exists (select 1 from catalog_material_sources s where s.material_id = m.id and s.classification_pending))
                """, Long.class);
        return new MaterialReview(types, notes, pending, total == null ? 0 : total);
    }

    // ------------------------------------------------------------------ productos: posibles duplicados

    public record ProductRef(Long id, String baseCode, boolean active, String dimensionsText) {}

    public record DuplicateGroup(String reason, String categoryName, String prefix, List<ProductRef> products) {}

    public record ConsolidationReport(int groups, int productsInvolved, List<DuplicateGroup> items, String notice) {}

    /**
     * Agrupa productos que probablemente son el mismo mueble registrado una vez por cada material: misma categoría,
     * mismas medidas y código con el mismo prefijo (p. ej. SOF-001-NOG y SOF-001-PAR). Las variantes de tamaño
     * (medidas distintas) no se agrupan. No modifica nada.
     */
    @Transactional(readOnly = true)
    public ConsolidationReport products() {
        CurrentUser.require(Perms.PRODUCTS_VIEW);
        record P(Long id, String code, boolean active, Long categoryId, String categoryName, String dims) {}
        List<P> list = jdbc.query("""
                select p.id, p.base_code, p.active, p.category_id, c.name,
                       coalesce(p.length::text, '') || 'x' || coalesce(p.width::text, '') || 'x' || coalesce(p.height::text, '') || 'x'
                       || coalesce(p.diameter::text, '') || ' ' || coalesce(p.dimension_unit, '')
                from products p join categories c on c.id = p.category_id order by p.base_code
                """, (rs, i) -> new P(rs.getLong(1), rs.getString(2), rs.getBoolean(3), rs.getLong(4), rs.getString(5), rs.getString(6)));
        Map<String, List<P>> byKey = new LinkedHashMap<>();
        for (P p : list) {
            if (p.dims().startsWith("xxx")) continue; // sin medidas: no hay base para comparar
            String prefix = prefix(p.code());
            byKey.computeIfAbsent(p.categoryId() + "|" + prefix + "|" + p.dims(), k -> new ArrayList<>()).add(p);
        }
        List<DuplicateGroup> groups = new ArrayList<>();
        for (List<P> g : byKey.values()) {
            if (g.size() < 2) continue;
            P first = g.get(0);
            groups.add(new DuplicateGroup("Misma categoría, mismas medidas y mismo código base: podrían ser un solo producto con opciones personalizables.",
                    first.categoryName(), prefix(first.code()), g.stream().map(p -> new ProductRef(p.id(), p.code(), p.active(), dims(p.dims()))).toList()));
        }
        int involved = groups.stream().mapToInt(x -> x.products().size()).sum();
        return new ConsolidationReport(groups.size(), involved, groups,
                "Reporte informativo: no se eliminó ni se fusionó ningún producto. Revisa cada grupo y, si corresponde, configura un solo producto base "
                        + "con sus opciones de tela y madera, y desactiva los demás.");
    }

    /** Prefijo del código: categoría y número de modelo (SOF-001-NOG → SOF-001). Los códigos sin sufijo se usan completos. */
    static String prefix(String code) {
        String[] parts = code.split("-");
        if (parts.length >= 3) return parts[0] + "-" + parts[1];
        return code;
    }

    private static String dims(String raw) {
        String[] p = raw.split(" ");
        String unit = p.length > 1 ? p[1] : "";
        String measures = Arrays.stream(p[0].split("x", -1)).filter(s -> !s.isEmpty())
                .map(s -> new BigDecimal(s).stripTrailingZeros().toPlainString()).reduce((a, b) -> a + " × " + b).orElse("");
        return measures + (unit.isEmpty() ? "" : " " + unit);
    }
}
