package com.barbaro.api.materials;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import com.barbaro.api.suppliers.Supplier;
import com.barbaro.api.suppliers.SupplierRepository;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MaterialService {
    private final MaterialTypeRepository types;
    private final MaterialGradeRepository grades;
    private final MaterialRepository materials;
    private final SupplierRepository suppliers;
    private final FileService files;
    private final AuditService audit;
    private final JdbcTemplate jdbc;

    // ---------------------------------------------------------------- DTOs
    public record TypeDto(Long id, String name, String code, String defaultUnit, String description, int sortOrder,
                          boolean active, long materialCount, List<GradeDto> grades, Long version) {}

    public record TypeRequest(@NotBlank(message = "Escribe el nombre.") @Size(max = 80) String name,
                              @NotBlank(message = "Escribe el código.") @Size(max = 10) String code,
                              String defaultUnit, @Size(max = 300) String description, Integer sortOrder, Boolean active,
                              Long version) {}

    public record GradeDto(Long id, Long materialTypeId, String name, String code, String description, int sortOrder,
                           boolean active, Long version) {}

    public record GradeRequest(@NotBlank(message = "Escribe el nombre.") @Size(max = 80) String name,
                               @NotBlank(message = "Escribe el código.") @Size(max = 10) String code,
                               @Size(max = 300) String description, Integer sortOrder, Boolean active, Long version) {}

    /** unitPrice sólo se incluye con COSTS_VIEW o PRICING_MANAGE. */
    public record MaterialDto(Long id, String code, String name, Long materialTypeId, String materialTypeName, Long gradeId,
                              String gradeName, String description, FileService.FileDto image, String colorHex, String unitCode,
                              BigDecimal unitPrice, String currency, Long supplierId, String supplierName, boolean active,
                              String notes, Instant updatedAt, Long version) {}

    public record MaterialRequest(@NotBlank(message = "Escribe el código.") @Size(max = 20) String code,
                                  @NotBlank(message = "Escribe el nombre.") @Size(max = 150) String name,
                                  @NotNull(message = "Selecciona el tipo de material.") Long materialTypeId,
                                  Long gradeId,
                                  @Size(max = 500) String description,
                                  Long imageFileId,
                                  @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Color no válido (ej. #A1B2C3).") String colorHex,
                                  @NotBlank(message = "Selecciona la unidad.") String unitCode,
                                  @DecimalMin(value = "0", message = "El precio no puede ser negativo.") BigDecimal unitPrice,
                                  Long supplierId,
                                  @Size(max = 1000) String notes,
                                  Long version) {}

    public MaterialService(MaterialTypeRepository types, MaterialGradeRepository grades, MaterialRepository materials,
                           SupplierRepository suppliers, FileService files, AuditService audit, JdbcTemplate jdbc) {
        this.types = types;
        this.grades = grades;
        this.materials = materials;
        this.suppliers = suppliers;
        this.files = files;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- Tipos
    @Transactional(readOnly = true)
    public List<TypeDto> listTypes() {
        Map<Long, List<GradeDto>> byType = grades.findAllByOrderBySortOrderAscNameAsc().stream()
                .map(MaterialService::toGradeDto).collect(Collectors.groupingBy(GradeDto::materialTypeId));
        Map<Long, Long> counts = new HashMap<>();
        jdbc.query("select material_type_id, count(*) from materials group by material_type_id",
                rs -> { counts.put(rs.getLong(1), rs.getLong(2)); });
        return types.findAllByOrderBySortOrderAscNameAsc().stream()
                .map(t -> new TypeDto(t.getId(), t.getName(), t.getCode(), t.getDefaultUnit(), t.getDescription(), t.getSortOrder(),
                        t.isActive(), counts.getOrDefault(t.getId(), 0L), byType.getOrDefault(t.getId(), List.of()), t.getVersion()))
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
        String code = Codes.segment(req.code());
        if (code == null || !code.matches("^[A-Z0-9]{2,10}$")) throw ApiException.field("code", "Usa de 2 a 10 letras o números.");
        types.findByCode(code).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("code", "Ya existe un tipo con ese código."); });
        types.findByNameIgnoreCase(req.name().trim()).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("name", "Ya existe un tipo con ese nombre."); });
        t.setName(req.name().trim());
        t.setCode(code);
        t.setDefaultUnit(Codes.blankToNull(req.defaultUnit()));
        t.setDescription(Codes.blankToNull(req.description()));
        if (req.sortOrder() != null) t.setSortOrder(req.sortOrder());
        if (req.active() != null) t.setActive(req.active());
    }

    // ---------------------------------------------------------------- Rangos
    @Transactional
    public GradeDto createGrade(Long typeId, GradeRequest req) {
        types.findById(typeId).orElseThrow(() -> ApiException.notFound("El tipo de material"));
        MaterialGrade g = new MaterialGrade();
        g.setMaterialTypeId(typeId);
        applyGrade(g, req, null);
        grades.save(g);
        audit.record("MATERIAL_GRADE_CREATED", "MATERIAL_GRADE", g.getId(), "Creó el rango comercial " + g.getName());
        return toGradeDto(g);
    }

    @Transactional
    public GradeDto updateGrade(Long id, GradeRequest req) {
        MaterialGrade g = grades.findById(id).orElseThrow(() -> ApiException.notFound("El rango comercial"));
        checkVersion(g.getVersion(), req.version());
        applyGrade(g, req, id);
        grades.save(g);
        audit.record("MATERIAL_GRADE_UPDATED", "MATERIAL_GRADE", id, "Modificó el rango comercial " + g.getName());
        return toGradeDto(g);
    }

    private void applyGrade(MaterialGrade g, GradeRequest req, Long id) {
        String code = Codes.segment(req.code());
        if (code == null || !code.matches("^[A-Z0-9]{1,10}$")) throw ApiException.field("code", "Usa de 1 a 10 letras o números.");
        grades.findByMaterialTypeIdAndCode(g.getMaterialTypeId(), code).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("code", "Ya existe un rango con ese código."); });
        g.setName(req.name().trim());
        g.setCode(code);
        g.setDescription(Codes.blankToNull(req.description()));
        if (req.sortOrder() != null) g.setSortOrder(req.sortOrder());
        if (req.active() != null) g.setActive(req.active());
    }

    // ---------------------------------------------------------------- Materiales
    @Transactional(readOnly = true)
    public PageResponse<MaterialDto> list(String q, Long typeId, Long gradeId, Long supplierId, Boolean active,
                                          Integer page, Integer size, String sort) {
        var pageable = Pagination.of(page, size, sort, Set.of("name", "code", "unitPrice", "updatedAt"), "name,asc");
        var result = materials.search(Codes.like(q), typeId, gradeId, supplierId, active, pageable);
        return PageResponse.of(result, toDtos(result.getContent()));
    }

    @Transactional(readOnly = true)
    public MaterialDto get(Long id) {
        return toDtos(List.of(find(id))).get(0);
    }

    @Transactional
    public MaterialDto create(MaterialRequest req) {
        Material m = new Material();
        applyMaterial(m, req, null);
        if (req.unitPrice() != null && req.unitPrice().signum() > 0) {
            CurrentUser.require(Perms.PRICING_MANAGE);
            m.setUnitPrice(req.unitPrice());
        }
        materials.save(m);
        audit.record("MATERIAL_CREATED", "MATERIAL", m.getId(), "Creó el material " + m.getCode() + " — " + m.getName());
        return get(m.getId());
    }

    @Transactional
    public MaterialDto update(Long id, MaterialRequest req) {
        Material m = find(id);
        checkVersion(m.getVersion(), req.version());
        BigDecimal before = m.getUnitPrice();
        applyMaterial(m, req, id);
        if (req.unitPrice() != null && req.unitPrice().compareTo(before) != 0) {
            CurrentUser.require(Perms.PRICING_MANAGE);
            m.setUnitPrice(req.unitPrice());
            audit.record("MATERIAL_PRICE_CHANGED", "MATERIAL", id,
                    "Cambió el precio del material " + m.getCode() + " — " + m.getName(),
                    Map.of("unitPrice", before), Map.of("unitPrice", req.unitPrice()));
        }
        materials.save(m);
        audit.record("MATERIAL_UPDATED", "MATERIAL", id, "Modificó el material " + m.getCode() + " — " + m.getName());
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

    private void applyMaterial(Material m, MaterialRequest req, Long id) {
        String code = Codes.normalize(req.code());
        if (code == null || code.isEmpty()) throw ApiException.field("code", "Escribe un código válido.");
        materials.findByCode(code).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("code", "Ya existe un material con ese código."); });
        types.findById(req.materialTypeId()).orElseThrow(() -> ApiException.field("materialTypeId", "El tipo de material no existe."));
        if (req.gradeId() != null) {
            MaterialGrade g = grades.findById(req.gradeId()).orElseThrow(() -> ApiException.field("gradeId", "El rango no existe."));
            if (!g.getMaterialTypeId().equals(req.materialTypeId())) {
                throw ApiException.field("gradeId", "El rango no pertenece al tipo de material seleccionado.");
            }
        }
        Integer unitExists = jdbc.queryForObject("select count(*) from measurement_units where code = ?", Integer.class, req.unitCode());
        if (unitExists == null || unitExists == 0) throw ApiException.field("unitCode", "La unidad no existe.");
        if (req.supplierId() != null && !suppliers.existsById(req.supplierId())) {
            throw ApiException.field("supplierId", "El proveedor no existe.");
        }
        m.setCode(code);
        m.setName(req.name().trim());
        m.setMaterialTypeId(req.materialTypeId());
        m.setGradeId(req.gradeId());
        m.setDescription(Codes.blankToNull(req.description()));
        m.setColorHex(Codes.blankToNull(req.colorHex()));
        m.setUnitCode(req.unitCode());
        m.setSupplierId(req.supplierId());
        m.setNotes(Codes.blankToNull(req.notes()));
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
        Map<Long, MaterialGrade> g = grades.findAllById(list.stream().map(Material::getGradeId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(MaterialGrade::getId, Function.identity()));
        Map<Long, Supplier> s = suppliers.findAllById(list.stream().map(Material::getSupplierId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Supplier::getId, Function.identity()));
        return list.stream().map(m -> new MaterialDto(m.getId(), m.getCode(), m.getName(), m.getMaterialTypeId(),
                Optional.ofNullable(t.get(m.getMaterialTypeId())).map(MaterialType::getName).orElse(null),
                m.getGradeId(), Optional.ofNullable(m.getGradeId()).map(g::get).map(MaterialGrade::getName).orElse(null),
                m.getDescription(), m.getImageFileId() == null ? null : files.dto(m.getImageFileId()), m.getColorHex(),
                m.getUnitCode(), costs ? m.getUnitPrice() : null, m.getCurrency(), m.getSupplierId(),
                Optional.ofNullable(m.getSupplierId()).map(s::get).map(Supplier::getTradeName).orElse(null),
                m.isActive(), m.getNotes(), m.getUpdatedAt(), m.getVersion())).toList();
    }

    static GradeDto toGradeDto(MaterialGrade g) {
        return new GradeDto(g.getId(), g.getMaterialTypeId(), g.getName(), g.getCode(), g.getDescription(), g.getSortOrder(),
                g.isActive(), g.getVersion());
    }

    private static void checkVersion(Long current, Long expected) {
        if (expected != null && !expected.equals(current)) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Material.class, expected);
        }
    }
}
