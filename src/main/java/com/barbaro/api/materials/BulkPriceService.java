package com.barbaro.api.materials;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Money;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Actualización central de precios por tipo de material (p. ej. todas las «Tela estándar» a $500/ML).
 * Primero una vista previa (tipo, precio actual, precio nuevo, cuántos materiales cambian); después la confirmación.
 * Sólo afecta el catálogo vigente: cotizaciones y pedidos conservan los importes de su snapshot.
 * Se excluyen los materiales con clasificación pendiente y los que usan otra unidad con cantidades ya capturadas.
 */
@Service
public class BulkPriceService {
    private final MaterialTypeRepository types;
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public BulkPriceService(MaterialTypeRepository types, JdbcTemplate jdbc, AuditService audit) {
        this.types = types;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public record Row(Long materialId, String name, boolean active, BigDecimal currentPrice, String currentUnit, BigDecimal newPrice,
                      String newUnit, boolean changes) {}

    public record Excluded(Long materialId, String name, String reason) {}

    public record Preview(Long typeId, String typeName, String typeCode, BigDecimal currentStandardPrice, BigDecimal newPrice, String unit,
                          int total, int affected, int unchanged, List<Row> rows, List<Excluded> excluded, String notice) {}

    public record ApplyRequest(@NotNull(message = "Indica el precio nuevo.") @DecimalMin(value = "0.01", message = "El precio debe ser mayor a cero.")
                               @Digits(integer = 10, fraction = 2, message = "Usa máximo dos decimales.") BigDecimal price,
                               @Size(max = 10) String unit,
                               @NotNull(message = "Confirma el número de materiales afectados.") Integer expectedAffected) {}

    public record ApplyResult(String batchId, int updated, Preview preview) {}

    private static void requireAdmin() {
        CurrentUser.require(Perms.PRICING_MANAGE);
        CurrentUser.require(Perms.SETTINGS_MANAGE);
    }

    @Transactional(readOnly = true)
    public Preview preview(Long typeId, BigDecimal price, String unit) {
        requireAdmin();
        MaterialType t = types.findById(typeId).orElseThrow(() -> ApiException.notFound("El tipo de material"));
        if (!t.isBulkPricing()) {
            throw ApiException.business("BULK_NOT_ALLOWED", "«" + t.getName() + "» no tiene tarifa general por tipo: sus materiales tienen precios distintos "
                    + "y se capturan uno por uno.");
        }
        BigDecimal newPrice = price != null ? price : t.getStandardPrice();
        if (newPrice == null || newPrice.signum() <= 0) throw ApiException.field("price", "Indica el precio nuevo por unidad.");
        newPrice = Money.money(newPrice);
        String targetUnit = unit == null || unit.isBlank() ? (t.getDefaultUnit() == null ? "ML" : t.getDefaultUnit()) : unit.trim().toUpperCase(Locale.ROOT);
        Boolean unitExists = jdbc.query("select active from measurement_units where code = ?", rs -> rs.next() ? rs.getBoolean(1) : null, targetUnit);
        if (unitExists == null) throw ApiException.field("unit", "La unidad no existe.");

        List<Row> rows = new ArrayList<>();
        List<Excluded> excluded = new ArrayList<>();
        final BigDecimal np = newPrice;
        jdbc.query("""
                select m.id, m.name, m.active, m.unit_price, m.unit_code,
                       exists (select 1 from catalog_material_sources s where s.material_id = m.id and s.classification_pending) as pending,
                       exists (select 1 from product_materials pm where pm.material_id = m.id and pm.unit_code <> ?) as conflict
                from materials m where m.material_type_id = ? order by m.name
                """, rs -> {
            Long id = rs.getLong(1);
            String name = rs.getString(2);
            String currentUnit = rs.getString(5);
            if (rs.getBoolean(6)) {
                excluded.add(new Excluded(id, name, "Clasificación pendiente de confirmar en el catálogo"));
                return;
            }
            if (!targetUnit.equals(currentUnit) && rs.getBoolean(7)) {
                excluded.add(new Excluded(id, name, "Usa " + currentUnit + " con cantidades ya capturadas en productos"));
                return;
            }
            BigDecimal current = rs.getBigDecimal(4);
            boolean changes = current == null || current.compareTo(np) != 0 || !targetUnit.equals(currentUnit);
            rows.add(new Row(id, name, rs.getBoolean(3), current, currentUnit, np, targetUnit, changes));
        }, targetUnit, typeId);
        int affected = (int) rows.stream().filter(Row::changes).count();
        return new Preview(t.getId(), t.getName(), t.getCode(), t.getStandardPrice(), newPrice, targetUnit, rows.size(), affected,
                rows.size() - affected, rows, excluded,
                "Las cotizaciones y pedidos ya generados conservan sus importes. Los borradores se actualizan sólo con «Actualizar precios».");
    }

    @Transactional
    public ApplyResult apply(Long typeId, ApplyRequest req) {
        requireAdmin();
        jdbc.queryForObject("select id from material_types where id = ? for update", Long.class, typeId);
        Preview p = preview(typeId, req.price(), req.unit());
        if (p.affected() != req.expectedAffected()) {
            throw ApiException.conflict("El número de materiales afectados cambió (" + p.affected() + " en lugar de " + req.expectedAffected()
                    + "). Revisa de nuevo la vista previa antes de confirmar.");
        }
        String batch = "BULK-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + "-" + typeId;
        int updated = 0;
        for (Row r : p.rows()) {
            if (!r.changes()) continue;
            jdbc.update("""
                    insert into material_price_changes (material_id, material_type_id, previous_price, new_price, previous_unit, new_unit,
                                                        source, batch_id, changed_by)
                    values (?, ?, ?, ?, ?, ?, 'BULK_UPDATE', ?, ?)
                    """, r.materialId(), typeId, r.currentPrice(), r.newPrice(), r.currentUnit(), r.newUnit(), batch, CurrentUser.id());
            updated += jdbc.update("update materials set unit_price = ?, unit_code = ?, updated_at = now(), version = version + 1 where id = ?",
                    r.newPrice(), r.newUnit(), r.materialId());
            jdbc.update("update catalog_material_sources set unit_confirmed = true where material_id = ?", r.materialId());
        }
        jdbc.update("update material_types set standard_price = ?, default_unit = ?, updated_at = now() where id = ?", p.newPrice(), p.unit(), typeId);
        audit.record("MATERIAL_BULK_PRICE", "MATERIAL_TYPE", typeId, "Aplicó la tarifa de $" + p.newPrice().toPlainString() + "/" + p.unit()
                        + " a " + updated + " materiales de «" + p.typeName() + "» (lote " + batch + ")",
                Map.of("standardPrice", String.valueOf(p.currentStandardPrice())), Map.of("standardPrice", p.newPrice().toPlainString()));
        return new ApplyResult(batch, updated, preview(typeId, p.newPrice(), p.unit()));
    }
}
