package com.barbaro.api.materials;

import com.barbaro.api.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.barbaro.api.materials.MaterialService.*;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Materiales")
public class MaterialController {
    private final MaterialService service;

    public MaterialController(MaterialService service) {
        this.service = service;
    }

    public record StatusRequest(@NotNull Boolean active) {}

    @GetMapping("/material-types")
    @PreAuthorize("hasAnyAuthority('PRODUCTS_VIEW','MATERIALS_MANAGE')")
    @Operation(summary = "Tipos de material con sus rangos comerciales")
    public List<TypeDto> types() {
        return service.listTypes();
    }

    @PostMapping("/material-types")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MATERIALS_MANAGE')")
    public TypeDto createType(@Valid @RequestBody TypeRequest req) {
        return service.createType(req);
    }

    @PatchMapping("/material-types/{id}")
    @PreAuthorize("hasAuthority('MATERIALS_MANAGE')")
    public TypeDto updateType(@PathVariable Long id, @Valid @RequestBody TypeRequest req) {
        return service.updateType(id, req);
    }

    @PostMapping("/material-types/{id}/grades")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MATERIALS_MANAGE')")
    @Operation(summary = "Agregar rango comercial (ej. Premium) a un tipo de material")
    public GradeDto createGrade(@PathVariable Long id, @Valid @RequestBody GradeRequest req) {
        return service.createGrade(id, req);
    }

    @PatchMapping("/material-grades/{id}")
    @PreAuthorize("hasAuthority('MATERIALS_MANAGE')")
    public GradeDto updateGrade(@PathVariable Long id, @Valid @RequestBody GradeRequest req) {
        return service.updateGrade(id, req);
    }

    @GetMapping("/materials")
    @PreAuthorize("hasAnyAuthority('PRODUCTS_VIEW','MATERIALS_MANAGE')")
    @Operation(summary = "Listar materiales (el precio sólo se incluye con permiso de costos)")
    public PageResponse<MaterialDto> list(@RequestParam(required = false) String q, @RequestParam(required = false) Long typeId,
                                          @RequestParam(required = false) Long gradeId, @RequestParam(required = false) Long supplierId,
                                          @RequestParam(required = false) Boolean active, @RequestParam(required = false) Integer page,
                                          @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        return service.list(q, typeId, gradeId, supplierId, active, page, size, sort);
    }

    @PostMapping("/materials")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MATERIALS_MANAGE')")
    public MaterialDto create(@Valid @RequestBody MaterialRequest req) {
        return service.create(req);
    }

    @GetMapping("/materials/{id}")
    @PreAuthorize("hasAnyAuthority('PRODUCTS_VIEW','MATERIALS_MANAGE')")
    public MaterialDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PatchMapping("/materials/{id}")
    @PreAuthorize("hasAuthority('MATERIALS_MANAGE')")
    @Operation(summary = "Editar material; cambiar su precio requiere PRICING_MANAGE")
    public MaterialDto update(@PathVariable Long id, @Valid @RequestBody MaterialRequest req) {
        return service.update(id, req);
    }

    @PatchMapping("/materials/{id}/status")
    @PreAuthorize("hasAuthority('MATERIALS_MANAGE')")
    public MaterialDto status(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        return service.setStatus(id, req.active());
    }
}
