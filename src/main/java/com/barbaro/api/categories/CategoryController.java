package com.barbaro.api.categories;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.barbaro.api.categories.CategoryService.*;

@RestController
@RequestMapping("/api/v1/categories")
@Tag(name = "Categorías")
public class CategoryController {
    private final CategoryService service;

    public CategoryController(CategoryService service) {
        this.service = service;
    }

    public record StatusRequest(@NotNull Boolean active) {}

    public record ReorderRequest(@NotEmpty List<Long> ids) {}

    @GetMapping
    @PreAuthorize("hasAnyAuthority('PRODUCTS_VIEW','CATEGORIES_MANAGE')")
    @Operation(summary = "Listar categorías")
    public List<CategoryDto> list(@RequestParam(required = false) String q, @RequestParam(required = false) Boolean active) {
        return service.list(q, active);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CATEGORIES_MANAGE')")
    public CategoryDto create(@Valid @RequestBody CategoryRequest req) {
        return service.create(req);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('PRODUCTS_VIEW','CATEGORIES_MANAGE')")
    public CategoryDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('CATEGORIES_MANAGE')")
    public CategoryDto update(@PathVariable Long id, @Valid @RequestBody CategoryRequest req) {
        return service.update(id, req);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('CATEGORIES_MANAGE')")
    public CategoryDto status(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        return service.setStatus(id, req.active());
    }

    @PostMapping("/reorder")
    @PreAuthorize("hasAuthority('CATEGORIES_MANAGE')")
    @Operation(summary = "Reorganizar el orden de las categorías")
    public List<CategoryDto> reorder(@Valid @RequestBody ReorderRequest req) {
        return service.reorder(req.ids());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('CATEGORIES_MANAGE')")
    @Operation(summary = "Eliminar categoría sin productos (si tiene productos, sólo puede desactivarse)")
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }
}
