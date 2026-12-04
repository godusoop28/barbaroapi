package com.barbaro.api.suppliers;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class SupplierService {
    private final SupplierRepository repo;
    private final AuditService audit;
    private final JdbcTemplate jdbc;

    public record SupplierDto(Long id, String tradeName, String legalName, String contactName, String phone, String email,
                              String address, String specialties, String paymentTerms, Integer leadTimeDays, String notes,
                              boolean active, Instant createdAt, Instant updatedAt, Long version, String serviceType) {}

    /** Servicio del proveedor, independiente de su nombre: el concepto (p. ej. «Mano de obra de tapicería») es lo que se muestra. */
    public static final java.util.Set<String> SERVICE_TYPES = java.util.Set.of("CARPENTRY", "UPHOLSTERY", "FREIGHT", "PACKAGING", "MATERIALS", "OTHER");

    public record SupplierRequest(@NotBlank(message = "Escribe el nombre comercial.") @Size(max = 150) String tradeName,
                                  @Size(max = 200) String legalName, @Size(max = 150) String contactName,
                                  @Size(max = 40) String phone, @Email(message = "Correo no válido.") @Size(max = 180) String email,
                                  @Size(max = 300) String address, @Size(max = 300) String specialties,
                                  @Size(max = 500) String paymentTerms, @Min(0) @Max(730) Integer leadTimeDays,
                                  @Size(max = 2000) String notes, Long version,
                                  @Pattern(regexp = "CARPENTRY|UPHOLSTERY|FREIGHT|PACKAGING|MATERIALS|OTHER", message = "Servicio no válido.") String serviceType) {
        public SupplierRequest(String tradeName, String legalName, String contactName, String phone, String email, String address,
                               String specialties, String paymentTerms, Integer leadTimeDays, String notes, Long version) {
            this(tradeName, legalName, contactName, phone, email, address, specialties, paymentTerms, leadTimeDays, notes, version, null);
        }
    }

    public record SupplierProductDto(Long productId, String baseCode, String name, BigDecimal cost, Integer leadTimeDays, String notes) {}

    /** Presupuesto de referencia de un proveedor dentro de un producto (no es una orden ni un pago). */
    public record SupplierProductCostDto(Long costItemId, Long productId, String baseCode, String categoryName, String dimensionsText,
                                         String concept, BigDecimal amount, BigDecimal quantity, BigDecimal total, String scaling,
                                         java.time.LocalDate budgetDate, String budgetReference, String validationStatus, boolean active) {}

    public record SupplierMaterialDto(Long materialId, String code, String name, String typeName, BigDecimal cost, String notes, boolean primary) {}

    public record MaterialLink(@NotNull Long materialId, @DecimalMin("0") BigDecimal cost, @Size(max = 300) String notes) {}

    public record MaterialsRequest(@NotNull @Valid List<MaterialLink> materials) {}

    public SupplierService(SupplierRepository repo, AuditService audit, JdbcTemplate jdbc) {
        this.repo = repo;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public PageResponse<SupplierDto> list(String q, Boolean active, Integer page, Integer size, String sort) {
        var pageable = Pagination.of(page, size, sort, Set.of("tradeName", "createdAt", "leadTimeDays"), "tradeName,asc");
        return PageResponse.of(repo.search(Codes.like(q), active, pageable), SupplierService::toDto);
    }

    @Transactional(readOnly = true)
    public SupplierDto get(Long id) {
        return toDto(find(id));
    }

    @Transactional
    public SupplierDto create(SupplierRequest req) {
        Supplier s = new Supplier();
        apply(s, req);
        repo.save(s);
        audit.record("SUPPLIER_CREATED", "SUPPLIER", s.getId(), "Registró al proveedor " + s.getTradeName());
        return toDto(s);
    }

    @Transactional
    public SupplierDto update(Long id, SupplierRequest req) {
        Supplier s = find(id);
        if (req.version() != null && !req.version().equals(s.getVersion())) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Supplier.class, id);
        }
        apply(s, req);
        repo.save(s);
        audit.record("SUPPLIER_UPDATED", "SUPPLIER", id, "Modificó al proveedor " + s.getTradeName());
        return toDto(s);
    }

    @Transactional
    public SupplierDto setStatus(Long id, boolean active) {
        Supplier s = find(id);
        s.setActive(active);
        repo.save(s);
        audit.record(active ? "SUPPLIER_ENABLED" : "SUPPLIER_DISABLED", "SUPPLIER", id, (active ? "Reactivó" : "Desactivó") + " al proveedor " + s.getTradeName());
        return toDto(s);
    }

    @Transactional(readOnly = true)
    public List<SupplierProductDto> products(Long id) {
        find(id);
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW);
        return jdbc.query("""
                select p.id, p.base_code, p.name, sp.cost, sp.lead_time_days, sp.notes
                from supplier_products sp join products p on p.id = sp.product_id
                where sp.supplier_id = ? order by p.base_code""",
                (rs, i) -> new SupplierProductDto(rs.getLong(1), rs.getString(2), rs.getString(3), costs ? rs.getBigDecimal(4) : null,
                        (Integer) rs.getObject(5), rs.getString(6)), id);
    }

    /** Productos con presupuestos de este proveedor: el importe varía por producto y por medida. */
    @Transactional(readOnly = true)
    public List<SupplierProductCostDto> productCosts(Long id) {
        find(id);
        return jdbc.query("""
                select ci.id, p.id as product_id, p.base_code, c.name as category_name, p.length, p.width, p.height, p.diameter, p.dimension_unit,
                       ci.concept, ci.amount, ci.quantity, ci.scaling, ci.budget_date, ci.budget_reference, ci.validation_status, ci.active
                from product_cost_items ci
                join products p on p.id = ci.product_id
                left join categories c on c.id = p.category_id
                where ci.supplier_id = ?
                order by p.base_code, ci.sort_order, ci.id""", (rs, i) -> {
            BigDecimal amount = rs.getBigDecimal("amount");
            BigDecimal qty = rs.getBigDecimal("quantity");
            String unit = rs.getString("dimension_unit");
            String dims = java.util.stream.Stream.of(rs.getBigDecimal("length"), rs.getBigDecimal("width"), rs.getBigDecimal("height"))
                    .filter(java.util.Objects::nonNull).map(v -> v.stripTrailingZeros().toPlainString())
                    .collect(java.util.stream.Collectors.joining(" × "));
            if (!dims.isEmpty()) dims += " " + unit;
            java.sql.Date d = rs.getDate("budget_date");
            return new SupplierProductCostDto(rs.getLong("id"), rs.getLong("product_id"), rs.getString("base_code"), rs.getString("category_name"),
                    dims.isEmpty() ? null : dims, rs.getString("concept"), amount, qty,
                    amount == null ? null : com.barbaro.api.common.Money.money(amount.multiply(qty)), rs.getString("scaling"),
                    d == null ? null : d.toLocalDate(), rs.getString("budget_reference"), rs.getString("validation_status"), rs.getBoolean("active"));
        }, id);
    }

    @Transactional(readOnly = true)
    public List<SupplierMaterialDto> materials(Long id) {
        find(id);
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW);
        return jdbc.query("""
                select m.id, m.code, m.name, t.name, sm.cost, sm.notes, (m.supplier_id = ?) as is_primary
                from materials m join material_types t on t.id = m.material_type_id
                left join supplier_materials sm on sm.material_id = m.id and sm.supplier_id = ?
                where m.supplier_id = ? or sm.supplier_id is not null
                order by t.name, m.name""",
                (rs, i) -> new SupplierMaterialDto(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        costs ? rs.getBigDecimal(5) : null, rs.getString(6), rs.getBoolean(7)), id, id, id);
    }

    @Transactional
    public List<SupplierMaterialDto> replaceMaterials(Long id, MaterialsRequest req) {
        Supplier s = find(id);
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW) || CurrentUser.has(Perms.PRICING_MANAGE);
        jdbc.update("delete from supplier_materials where supplier_id = ?", id);
        for (MaterialLink m : req.materials()) {
            Integer exists = jdbc.queryForObject("select count(*) from materials where id = ?", Integer.class, m.materialId());
            if (exists == null || exists == 0) throw ApiException.field("materials", "Un material no existe.");
            jdbc.update("insert into supplier_materials (supplier_id, material_id, cost, notes) values (?, ?, ?, ?) on conflict do nothing",
                    id, m.materialId(), costs ? m.cost() : null, Codes.blankToNull(m.notes()));
        }
        audit.record("SUPPLIER_UPDATED", "SUPPLIER", id, "Actualizó los materiales suministrados por " + s.getTradeName());
        return materials(id);
    }

    public Supplier find(Long id) {
        return repo.findById(id).orElseThrow(() -> ApiException.notFound("El proveedor"));
    }

    private static void apply(Supplier s, SupplierRequest r) {
        s.setTradeName(r.tradeName().trim());
        s.setLegalName(Codes.blankToNull(r.legalName()));
        s.setContactName(Codes.blankToNull(r.contactName()));
        s.setPhone(Codes.blankToNull(r.phone()));
        s.setEmail(r.email() == null || r.email().isBlank() ? null : r.email().trim().toLowerCase(Locale.ROOT));
        s.setAddress(Codes.blankToNull(r.address()));
        s.setSpecialties(Codes.blankToNull(r.specialties()));
        s.setPaymentTerms(Codes.blankToNull(r.paymentTerms()));
        s.setLeadTimeDays(r.leadTimeDays());
        s.setNotes(Codes.blankToNull(r.notes()));
        s.setServiceType(Codes.blankToNull(r.serviceType()));
    }

    public static SupplierDto toDto(Supplier s) {
        return new SupplierDto(s.getId(), s.getTradeName(), s.getLegalName(), s.getContactName(), s.getPhone(), s.getEmail(),
                s.getAddress(), s.getSpecialties(), s.getPaymentTerms(), s.getLeadTimeDays(), s.getNotes(), s.isActive(),
                s.getCreatedAt(), s.getUpdatedAt(), s.getVersion(), s.getServiceType());
    }
}
