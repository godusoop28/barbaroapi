package com.barbaro.api.attributes;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.barbaro.api.materials.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AttributeService {
    private final AttributeRepository attributes;
    private final AttributeOptionRepository options;
    private final MaterialRepository materials;
    private final MaterialGradeRepository grades;
    private final MaterialTypeRepository types;
    private final FileService files;
    private final AuditService audit;

    public record OptionDto(Long id, Long attributeId, String code, String name, Long materialId, String materialName,
                            Long materialGradeId, String materialGradeName, String colorHex, FileService.FileDto image,
                            int sortOrder, boolean active, Long version) {}

    public record AttributeDto(Long id, String name, String code, String description, Long materialTypeId,
                               String materialTypeName, boolean affectsPrice, boolean active, int sortOrder,
                               List<OptionDto> options, Long version) {}

    public record AttributeRequest(@NotBlank(message = "Escribe el nombre.") @Size(max = 80) String name,
                                   @NotBlank(message = "Escribe el código.") @Size(max = 10) String code,
                                   @Size(max = 300) String description, Long materialTypeId, Boolean affectsPrice,
                                   Boolean active, Integer sortOrder, Long version) {}

    public record OptionRequest(@NotBlank(message = "Escribe el nombre.") @Size(max = 120) String name,
                                @NotBlank(message = "Escribe el código.") @Size(max = 10) String code,
                                Long materialId, Long materialGradeId,
                                @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Color no válido.") String colorHex,
                                Long imageFileId, Integer sortOrder, Boolean active, Long version) {}

    public AttributeService(AttributeRepository attributes, AttributeOptionRepository options, MaterialRepository materials,
                            MaterialGradeRepository grades, MaterialTypeRepository types, FileService files, AuditService audit) {
        this.attributes = attributes;
        this.options = options;
        this.materials = materials;
        this.grades = grades;
        this.types = types;
        this.files = files;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<AttributeDto> list() {
        List<Attribute> all = attributes.findAllByOrderBySortOrderAscNameAsc();
        Map<Long, List<OptionDto>> byAttr = toOptionDtos(options.findAllByOrderBySortOrderAscNameAsc()).stream()
                .collect(Collectors.groupingBy(OptionDto::attributeId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, String> typeNames = types.findAll().stream().collect(Collectors.toMap(MaterialType::getId, MaterialType::getName));
        return all.stream().map(a -> toDto(a, byAttr.getOrDefault(a.getId(), List.of()), typeNames)).toList();
    }

    @Transactional(readOnly = true)
    public AttributeDto get(Long id) {
        return list().stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow(() -> ApiException.notFound("La característica"));
    }

    @Transactional(readOnly = true)
    public List<OptionDto> listOptions(Long attributeId) {
        find(attributeId);
        return toOptionDtos(options.findByAttributeIdOrderBySortOrderAscNameAsc(attributeId));
    }

    @Transactional
    public AttributeDto create(AttributeRequest req) {
        Attribute a = new Attribute();
        apply(a, req, null);
        attributes.save(a);
        audit.record("ATTRIBUTE_CREATED", "ATTRIBUTE", a.getId(), "Creó la característica " + a.getName());
        return get(a.getId());
    }

    @Transactional
    public AttributeDto update(Long id, AttributeRequest req) {
        Attribute a = find(id);
        checkVersion(a.getVersion(), req.version());
        apply(a, req, id);
        attributes.save(a);
        audit.record("ATTRIBUTE_UPDATED", "ATTRIBUTE", id, "Modificó la característica " + a.getName());
        return get(id);
    }

    private void apply(Attribute a, AttributeRequest req, Long id) {
        String code = Codes.segment(req.code());
        if (code == null || !code.matches("^[A-Z0-9]{1,10}$")) throw ApiException.field("code", "Usa de 1 a 10 letras o números.");
        attributes.findByCode(code).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("code", "Ya existe una característica con ese código."); });
        attributes.findByNameIgnoreCase(req.name().trim()).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("name", "Ya existe una característica con ese nombre."); });
        if (req.materialTypeId() != null && !types.existsById(req.materialTypeId())) {
            throw ApiException.field("materialTypeId", "El tipo de material no existe.");
        }
        a.setName(req.name().trim());
        a.setCode(code);
        a.setDescription(Codes.blankToNull(req.description()));
        a.setMaterialTypeId(req.materialTypeId());
        if (req.affectsPrice() != null) a.setAffectsPrice(req.affectsPrice());
        if (req.active() != null) a.setActive(req.active());
        if (req.sortOrder() != null) a.setSortOrder(req.sortOrder());
    }

    @Transactional
    public OptionDto createOption(Long attributeId, OptionRequest req) {
        Attribute a = find(attributeId);
        AttributeOption o = new AttributeOption();
        o.setAttributeId(attributeId);
        applyOption(a, o, req, null);
        options.save(o);
        audit.record("ATTRIBUTE_OPTION_CREATED", "ATTRIBUTE_OPTION", o.getId(), "Agregó la opción " + o.getName() + " a " + a.getName());
        return toOptionDtos(List.of(o)).get(0);
    }

    @Transactional
    public OptionDto updateOption(Long optionId, OptionRequest req) {
        AttributeOption o = options.findById(optionId).orElseThrow(() -> ApiException.notFound("La opción"));
        checkVersion(o.getVersion(), req.version());
        Attribute a = find(o.getAttributeId());
        applyOption(a, o, req, optionId);
        options.save(o);
        audit.record("ATTRIBUTE_OPTION_UPDATED", "ATTRIBUTE_OPTION", optionId, "Modificó la opción " + o.getName() + " de " + a.getName());
        return toOptionDtos(List.of(o)).get(0);
    }

    private void applyOption(Attribute a, AttributeOption o, OptionRequest req, Long id) {
        String code = Codes.segment(req.code());
        if (code == null || !code.matches("^[A-Z0-9]{1,10}$")) throw ApiException.field("code", "Usa de 1 a 10 letras o números (ej. NOG).");
        options.findByAttributeIdAndCode(a.getId(), code).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("code", "Ya existe una opción con ese código en esta característica."); });
        if (req.materialId() != null) {
            Material m = materials.findById(req.materialId()).orElseThrow(() -> ApiException.field("materialId", "El material no existe."));
            if (a.getMaterialTypeId() != null && !a.getMaterialTypeId().equals(m.getMaterialTypeId())) {
                throw ApiException.field("materialId", "El material no corresponde al tipo de material de esta característica.");
            }
        }
        if (req.materialGradeId() != null) {
            MaterialGrade g = grades.findById(req.materialGradeId()).orElseThrow(() -> ApiException.field("materialGradeId", "El rango no existe."));
            if (a.getMaterialTypeId() != null && !a.getMaterialTypeId().equals(g.getMaterialTypeId())) {
                throw ApiException.field("materialGradeId", "El rango no corresponde al tipo de material de esta característica.");
            }
        }
        if (req.materialId() != null && req.materialGradeId() != null) {
            throw ApiException.field("materialGradeId", "Vincula la opción a un material concreto o a un rango comercial, no a ambos.");
        }
        o.setCode(code);
        o.setName(req.name().trim());
        o.setMaterialId(req.materialId());
        o.setMaterialGradeId(req.materialGradeId());
        o.setColorHex(Codes.blankToNull(req.colorHex()));
        if (req.sortOrder() != null) o.setSortOrder(req.sortOrder());
        if (req.active() != null) o.setActive(req.active());
        if (!Objects.equals(o.getImageFileId(), req.imageFileId())) {
            files.unlink(o.getImageFileId());
            files.link(req.imageFileId(), StoredFile.Purpose.OPTION_IMAGE);
            o.setImageFileId(req.imageFileId());
        }
    }

    public List<OptionDto> toOptionDtos(List<AttributeOption> list) {
        Map<Long, Material> mats = materials.findAllById(list.stream().map(AttributeOption::getMaterialId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Material::getId, Function.identity()));
        Map<Long, MaterialGrade> grs = grades.findAllById(list.stream().map(AttributeOption::getMaterialGradeId).filter(Objects::nonNull).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(MaterialGrade::getId, Function.identity()));
        return list.stream().map(o -> {
            Material m = o.getMaterialId() == null ? null : mats.get(o.getMaterialId());
            MaterialGrade g = o.getMaterialGradeId() == null ? null : grs.get(o.getMaterialGradeId());
            Long imageId = o.getImageFileId() != null ? o.getImageFileId() : (m != null ? m.getImageFileId() : null);
            String color = o.getColorHex() != null ? o.getColorHex() : (m != null ? m.getColorHex() : null);
            return new OptionDto(o.getId(), o.getAttributeId(), o.getCode(), o.getName(), o.getMaterialId(),
                    m == null ? null : m.getName(), o.getMaterialGradeId(), g == null ? null : g.getName(), color,
                    imageId == null ? null : files.dto(imageId), o.getSortOrder(), o.isActive(), o.getVersion());
        }).toList();
    }

    private Attribute find(Long id) {
        return attributes.findById(id).orElseThrow(() -> ApiException.notFound("La característica"));
    }

    private static AttributeDto toDto(Attribute a, List<OptionDto> opts, Map<Long, String> typeNames) {
        return new AttributeDto(a.getId(), a.getName(), a.getCode(), a.getDescription(), a.getMaterialTypeId(),
                a.getMaterialTypeId() == null ? null : typeNames.get(a.getMaterialTypeId()), a.isAffectsPrice(), a.isActive(),
                a.getSortOrder(), opts, a.getVersion());
    }

    private static void checkVersion(Long current, Long expected) {
        if (expected != null && !expected.equals(current)) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Attribute.class, expected);
        }
    }
}
