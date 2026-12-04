package com.barbaro.api.materials;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.barbaro.api.pricing.PricingModel;
import com.barbaro.api.pricing.PricingService;
import com.barbaro.api.products.ProductMaterialRepository;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import com.barbaro.api.suppliers.Supplier;
import com.barbaro.api.suppliers.SupplierRepository;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MaterialService {
    private final MaterialTypeRepository types;
    private final MaterialRepository materials;
    private final ProductMaterialRepository composition;
    private final SupplierRepository suppliers;
    private final PricingService pricing;
    private final FileService files;
    private final AuditService audit;
    private final JdbcTemplate jdbc;

    // ---------------------------------------------------------------- DTOs
    /** costBasis PER_PRODUCT: sus materiales se costean con el precio del carpintero por mueble. */
    public record TypeDto(Long id, String name, String code, String defaultUnit, int sortOrder, boolean active, long materialCount,
                          PricingModel.CostBasis costBasis, Long version, BigDecimal standardPrice, boolean bulkPricing) {}

    public record TypeRequest(@NotBlank(message = "Escribe el nombre.") @Size(max = 80) String name,
                              @Size(max = 10) String code, String defaultUnit, Integer sortOrder, Boolean active,
                              PricingModel.CostBasis costBasis, Long version) {}

    /**
     * priceStatus: CONFIRMED (precio capturado o definido por regla), PENDING (sin precio: no es cero), INACTIVE o
     * PER_PRODUCT (madera/carpintería: el carpintero da el precio en cada mueble; no requiere precio por unidad).
     * unitPrice, effectiveUnitPrice y ruleSummary sólo se incluyen con COSTS_VIEW o PRICING_MANAGE.
     */
    public record MaterialDto(Long id, String name, Long materialTypeId, String materialTypeName, FileService.FileDto image,
                              String unitCode, BigDecimal unitPrice, BigDecimal effectiveUnitPrice, String ruleSummary,
                              String priceStatus, PricingModel.CostBasis costBasis, String currency, Long supplierId, String supplierName, boolean active,
                              long productsCount, Instant updatedAt, Long version) {}

    public record MaterialRequest(@NotBlank(message = "Escribe el nombre del material.") @Size(max = 150) String name,
                                  @NotNull(message = "Selecciona el tipo de material.") Long materialTypeId,
                                  @NotBlank(message = "Selecciona la unidad de medida.") String unitCode,
                                  @DecimalMin(value = "0.0001", message = "El precio debe ser mayor a cero. Déjalo vacío si aún está pendiente.")
                                  @Digits(integer = 10, fraction = 4, message = "Usa máximo cuatro decimales.") BigDecimal unitPrice,
                                  Long supplierId,
                                  Long imageFileId,
                                  Boolean active,
                                  Long version) {}

    public MaterialService(MaterialTypeRepository types, MaterialRepository materials, ProductMaterialRepository composition,
                           SupplierRepository suppliers, PricingService pricing, FileService files, AuditService audit, JdbcTemplate jdbc) {
        this.types = types;
        this.materials = materials;
        this.composition = composition;
        this.suppliers = suppliers;
        this.pricing = pricing;
        this.files = files;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- Tipos
    @Transactional(readOnly = true)
    public List<TypeDto> listTypes() {
        Map<Long, Long> counts = new HashMap<>();
        jdbc.query("select material_type_id, count(*) from materials group by material_type_id",
                rs -> { counts.put(rs.getLong(1), rs.getLong(2)); });
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW) || CurrentUser.has(Perms.PRICING_MANAGE);
        return types.findAllByOrderBySortOrderAscNameAsc().stream()
                .map(t -> new TypeDto(t.getId(), t.getName(), t.getCode(), t.getDefaultUnit(), t.getSortOrder(), t.isActive(),
                        counts.getOrDefault(t.getId(), 0L), t.getCostBasis(), t.getVersion(), costs ? t.getStandardPrice() : null, t.isBulkPricing()))
                .toList();
    }

    @Transactional
    public TypeDto createType(TypeRequest req) {
        MaterialType t = new MaterialType();
        applyType(t, req, null);
        types.save(t);
        audit.record("MATERIAL_TYPE_CREATED", "MATERIAL_TYPE", t.getId(), "Creó el tipo de material " + t.getName());
        return listTypes().stream().filter(x -> x.id().equals(t.getId())).findFirst().orElseThrow();
    }

    @Transactional
    public TypeDto updateType(Long id, TypeRequest req) {
        MaterialType t = types.findById(id).orElseThrow(() -> ApiException.notFound("El tipo de material"));
        checkVersion(t.getVersion(), req.version());
        applyType(t, req, id);
        types.save(t);
        audit.record("MATERIAL_TYPE_UPDATED", "MATERIAL_TYPE", id, "Modificó el tipo de material " + t.getName());
        return listTypes().stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }

    private void applyType(MaterialType t, TypeRequest req, Long id) {
        String code = req.code() == null || req.code().isBlank() ? (t.getCode() != null ? t.getCode() : codeFromName(req.name())) : Codes.segment(req.code());
        if (code == null || !code.matches("^[A-Z0-9]{2,10}$")) throw ApiException.field("code", "Usa de 2 a 10 letras o números.");
        String base = code;
        int n = 2;
        while (true) {
            final String candidate = code;
            Optional<MaterialType> other = types.findByCode(candidate).filter(x -> !x.getId().equals(id));
            if (other.isEmpty()) break;
            if (req.code() != null && !req.code().isBlank()) throw ApiException.field("code", "Ya existe un tipo con ese código.");
            code = (base.length() > 8 ? base.substring(0, 8) : base) + n++;
        }
        types.findByNameIgnoreCase(req.name().trim()).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("name", "Ya existe un tipo con ese nombre."); });
        t.setName(req.name().trim());
        t.setCode(code);
        t.setDefaultUnit(Codes.blankToNull(req.defaultUnit()));
        if (req.costBasis() != null) t.setCostBasis(req.costBasis());
        if (req.sortOrder() != null) t.setSortOrder(req.sortOrder());
        if (req.active() != null) t.setActive(req.active());
    }

    private static String codeFromName(String name) {
        String s = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (s.length() < 2) s = "TIPO";
        return s.length() > 6 ? s.substring(0, 6) : s;
    }

    // ---------------------------------------------------------------- Materiales
    @Transactional(readOnly = true)
    public PageResponse<MaterialDto> list(String q, Long typeId, Long supplierId, Boolean active, Boolean pending,
                                          Integer page, Integer size, String sort) {
        var pageable = Pagination.of(page, size, sort, Set.of("name", "unitPrice", "updatedAt"), "name,asc");
        var result = materials.search(Codes.like(q), typeId, supplierId, active, Boolean.TRUE.equals(pending), Boolean.FALSE.equals(pending), pageable);
        return PageResponse.of(result, toDtos(result.getContent()));
    }

    @Transactional(readOnly = true)
    public MaterialDto get(Long id) {
        return toDtos(List.of(find(id))).get(0);
    }

    @Transactional
    public MaterialDto create(MaterialRequest req) {
        Material m = new Material();
        apply(m, req, null);
        if (req.unitPrice() != null) {
            CurrentUser.require(Perms.PRICING_MANAGE);
            m.setUnitPrice(req.unitPrice());
        }
        materials.save(m);
        audit.record("MATERIAL_CREATED", "MATERIAL", m.getId(), "Creó el material " + m.getName()
                + (m.getUnitPrice() == null ? " (precio pendiente)" : ""));
        return get(m.getId());
    }

    @Transactional
    public MaterialDto update(Long id, MaterialRequest req) {
        Material m = find(id);
        checkVersion(m.getVersion(), req.version());
        BigDecimal before = m.getUnitPrice();
        String beforeUnit = m.getUnitCode();
        apply(m, req, id);
        if (!Objects.equals(beforeUnit, m.getUnitCode())) {
            long used = composition.countProductsUsing(id);
            if (used > 0) {
                throw ApiException.field("unitCode", "El material se usa en " + used + (used == 1 ? " producto" : " productos")
                        + " con cantidades en " + beforeUnit + ". Para cambiar la unidad, crea un material nuevo o actualiza primero esos productos.");
            }
        }
        boolean priceChanged = before == null ? req.unitPrice() != null : req.unitPrice() == null || req.unitPrice().compareTo(before) != 0;
        if (priceChanged) {
            CurrentUser.require(Perms.PRICING_MANAGE);
            m.setUnitPrice(req.unitPrice());
            Map<String, Object> b = new HashMap<>();
            b.put("unitPrice", before);
            Map<String, Object> a = new HashMap<>();
            a.put("unitPrice", req.unitPrice());
            audit.record("MATERIAL_PRICE_CHANGED", "MATERIAL", id, "Cambió el precio del material " + m.getName(), b, a);
        }
        materials.save(m);
        audit.record("MATERIAL_UPDATED", "MATERIAL", id, "Modificó el material " + m.getName());
        return get(id);
    }

    @Transactional
    public MaterialDto setStatus(Long id, boolean active) {
        Material m = find(id);
        m.setActive(active);
        materials.save(m);
        audit.record(active ? "MATERIAL_ENABLED" : "MATERIAL_DISABLED", "MATERIAL", id,
                (active ? "Reactivó" : "Desactivó") + " el material " + m.getName());
        return get(id);
    }

    private void apply(Material m, MaterialRequest req, Long id) {
        MaterialType type = types.findById(req.materialTypeId()).orElseThrow(() -> ApiException.field("materialTypeId", "El tipo de material no existe."));
        String name = req.name().trim();
        boolean dup = id == null ? materials.existsByMaterialTypeIdAndNameIgnoreCase(type.getId(), name) : materials.existsOther(type.getId(), name, id);
        if (dup) throw ApiException.field("name", "Ya existe un material «" + name + "» en " + type.getName() + ".");
        Boolean unitActive = jdbc.query("select active from measurement_units where code = ?", rs -> rs.next() ? rs.getBoolean(1) : null, req.unitCode());
        if (unitActive == null) throw ApiException.field("unitCode", "La unidad no existe.");
        if (!unitActive && !req.unitCode().equals(m.getUnitCode())) throw ApiException.field("unitCode", "Esa unidad ya no está disponible.");
        if (req.supplierId() != null && !suppliers.existsById(req.supplierId())) {
            throw ApiException.field("supplierId", "El proveedor no existe.");
        }
        m.setName(name);
        m.setMaterialTypeId(type.getId());
        m.setUnitCode(req.unitCode());
        m.setSupplierId(req.supplierId());
        if (req.active() != null) m.setActive(req.active());
        if (!Objects.equals(m.getImageFileId(), req.imageFileId())) {
            files.unlink(m.getImageFileId());
            files.link(req.imageFileId(), StoredFile.Purpose.MATERIAL_IMAGE);
            m.setImageFileId(req.imageFileId());
        }
    }

    private Material find(Long id) {
        return materials.findById(id).orElseThrow(() -> ApiException.notFound("El material"));
    }

    public List<MaterialDto> toDtos(List<Material> list) {
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW) || CurrentUser.has(Perms.PRICING_MANAGE);
        Map<Long, MaterialType> t = types.findAllById(list.stream().map(Material::getMaterialTypeId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(MaterialType::getId, Function.identity()));
        Map<Long, Supplier> s = suppliers.findAllById(list.stream().map(Material::getSupplierId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Supplier::getId, Function.identity()));
        Map<Long, PricingModel.MaterialResult> eff = pricing.effectivePrices(list);
        Map<Long, Long> usage = new HashMap<>();
        if (!list.isEmpty()) {
            jdbc.query("select material_id, count(distinct product_id) from product_materials where material_id = any(?) group by material_id",
                    rs -> { usage.put(rs.getLong(1), rs.getLong(2)); }, (Object) list.stream().map(Material::getId).toArray(Long[]::new));
        }
        return list.stream().map(m -> {
            PricingModel.MaterialResult e = eff.get(m.getId());
            boolean pending = e == null || e.pending();
            PricingModel.CostBasis basis = Optional.ofNullable(t.get(m.getMaterialTypeId())).map(MaterialType::getCostBasis)
                    .orElse(PricingModel.CostBasis.PER_UNIT);
            String status = !m.isActive() ? "INACTIVE" : basis == PricingModel.CostBasis.PER_PRODUCT ? "PER_PRODUCT"
                    : pending ? "PENDING" : "CONFIRMED";
            return new MaterialDto(m.getId(), m.getName(), m.getMaterialTypeId(),
                    Optional.ofNullable(t.get(m.getMaterialTypeId())).map(MaterialType::getName).orElse(null),
                    m.getImageFileId() == null ? null : files.dto(m.getImageFileId()), m.getUnitCode(),
                    costs ? m.getUnitPrice() : null, costs && !pending ? e.unitPrice() : null, costs && e != null ? e.ruleDescription() : null,
                    status, basis, m.getCurrency(), m.getSupplierId(),
                    Optional.ofNullable(m.getSupplierId()).map(s::get).map(Supplier::getTradeName).orElse(null),
                    m.isActive(), usage.getOrDefault(m.getId(), 0L), m.getUpdatedAt(), m.getVersion());
        }).toList();
    }

    private static void checkVersion(Long current, Long expected) {
        if (expected != null && !expected.equals(current)) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Material.class, expected);
        }
    }
}
