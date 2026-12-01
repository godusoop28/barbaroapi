package com.barbaro.api.categories;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class CategoryService {
    private final CategoryRepository repo;
    private final FileService files;
    private final AuditService audit;

    public record CategoryDto(Long id, String name, String code, String description, FileService.FileDto image, int sortOrder,
                              boolean active, long productCount, Instant createdAt, Instant updatedAt, Long version) {}

    public record CategoryRequest(@NotBlank(message = "Escribe el nombre.") @Size(max = 120) String name,
                                  @NotBlank(message = "Escribe el prefijo.") @Size(max = 10) String code,
                                  @Size(max = 500) String description, Long imageFileId, Integer sortOrder, Long version) {}

    public CategoryService(CategoryRepository repo, FileService files, AuditService audit) {
        this.repo = repo;
        this.files = files;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<CategoryDto> list(String q, Boolean active) {
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] r : repo.productCounts()) counts.put(((Number) r[0]).longValue(), ((Number) r[1]).longValue());
        return repo.search(Codes.like(q), active).stream().map(c -> toDto(c, counts.getOrDefault(c.getId(), 0L))).toList();
    }

    @Transactional(readOnly = true)
    public CategoryDto get(Long id) {
        Category c = find(id);
        return toDto(c, repo.hasProducts(id) ? 1 : 0);
    }

    @Transactional
    public CategoryDto create(CategoryRequest req) {
        String code = validCode(req.code());
        repo.findByCode(code).ifPresent(x -> { throw ApiException.field("code", "Ya existe una categoría con ese prefijo."); });
        repo.findByNameIgnoreCase(req.name().trim()).ifPresent(x -> { throw ApiException.field("name", "Ya existe una categoría con ese nombre."); });
        Category c = new Category();
        c.setName(req.name().trim());
        c.setCode(code);
        c.setDescription(Codes.blankToNull(req.description()));
        c.setSortOrder(req.sortOrder() != null ? req.sortOrder() : repo.maxSortOrder() + 1);
        if (req.imageFileId() != null) {
            files.link(req.imageFileId(), StoredFile.Purpose.CATEGORY_IMAGE);
            c.setImageFileId(req.imageFileId());
        }
        repo.save(c);
        audit.record("CATEGORY_CREATED", "CATEGORY", c.getId(), "Creó la categoría " + c.getName());
        return toDto(c, 0);
    }

    @Transactional
    public CategoryDto update(Long id, CategoryRequest req) {
        Category c = find(id);
        if (req.version() != null && !req.version().equals(c.getVersion())) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Category.class, id);
        }
        String code = validCode(req.code());
        repo.findByCode(code).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("code", "Ya existe una categoría con ese prefijo."); });
        repo.findByNameIgnoreCase(req.name().trim()).filter(x -> !x.getId().equals(id))
                .ifPresent(x -> { throw ApiException.field("name", "Ya existe una categoría con ese nombre."); });
        // Cambiar el prefijo NO modifica códigos de productos existentes (se preservan códigos históricos);
        // sólo afecta a los productos nuevos.
        c.setName(req.name().trim());
        c.setCode(code);
        c.setDescription(Codes.blankToNull(req.description()));
        if (req.sortOrder() != null) c.setSortOrder(req.sortOrder());
        if (!Objects.equals(c.getImageFileId(), req.imageFileId())) {
            files.unlink(c.getImageFileId());
            files.link(req.imageFileId(), StoredFile.Purpose.CATEGORY_IMAGE);
            c.setImageFileId(req.imageFileId());
        }
        repo.save(c);
        audit.record("CATEGORY_UPDATED", "CATEGORY", c.getId(), "Modificó la categoría " + c.getName());
        return toDto(c, repo.hasProducts(id) ? 1 : 0);
    }

    @Transactional
    public CategoryDto setStatus(Long id, boolean active) {
        Category c = find(id);
        c.setActive(active);
        repo.save(c);
        audit.record(active ? "CATEGORY_ENABLED" : "CATEGORY_DISABLED", "CATEGORY", id,
                (active ? "Reactivó" : "Desactivó") + " la categoría " + c.getName());
        return toDto(c, repo.hasProducts(id) ? 1 : 0);
    }

    @Transactional
    public List<CategoryDto> reorder(List<Long> ids) {
        Map<Long, Category> all = new HashMap<>();
        repo.findAll().forEach(c -> all.put(c.getId(), c));
        int i = 1;
        for (Long id : ids) {
            Category c = all.get(id);
            if (c == null) throw ApiException.field("ids", "Una de las categorías no existe.");
            c.setSortOrder(i++);
        }
        repo.saveAll(all.values());
        audit.record("CATEGORIES_REORDERED", "CATEGORY", null, "Reorganizó las categorías");
        return list(null, null);
    }

    /** Eliminación definitiva sólo si nunca tuvo productos (ni operaciones relacionadas). */
    @Transactional
    public void delete(Long id) {
        Category c = find(id);
        if (repo.hasProducts(id)) {
            throw ApiException.business("CATEGORY_IN_USE", "La categoría tiene productos. Puedes desactivarla, pero no eliminarla.");
        }
        files.unlink(c.getImageFileId());
        repo.delete(c);
        audit.record("CATEGORY_DELETED", "CATEGORY", id, "Eliminó la categoría " + c.getName());
    }

    private Category find(Long id) {
        return repo.findById(id).orElseThrow(() -> ApiException.notFound("La categoría"));
    }

    private static String validCode(String raw) {
        String code = Codes.segment(raw);
        if (code == null || !code.matches("^[A-Z0-9]{2,10}$")) {
            throw ApiException.field("code", "El prefijo debe tener de 2 a 10 letras o números (ej. SOF).");
        }
        return code;
    }

    private CategoryDto toDto(Category c, long count) {
        return new CategoryDto(c.getId(), c.getName(), c.getCode(), c.getDescription(),
                c.getImageFileId() == null ? null : files.dto(c.getImageFileId()), c.getSortOrder(), c.isActive(), count,
                c.getCreatedAt(), c.getUpdatedAt(), c.getVersion());
    }
}
