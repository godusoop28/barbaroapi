package com.barbaro.api.products;

import com.barbaro.api.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static com.barbaro.api.products.ProductDtos.*;

@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "Productos")
public class ProductController {
    private final ProductService service;

    public ProductController(ProductService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Operation(summary = "Buscar productos por nombre, código base o de configuración, categoría, material, proveedor y estado")
    public PageResponse<ProductListItem> list(@RequestParam(required = false) String q, @RequestParam(required = false) Long categoryId,
                                              @RequestParam(required = false) Boolean active, @RequestParam(required = false) Long materialId,
                                              @RequestParam(required = false) Long supplierId, @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        return service.list(q, categoryId, active, materialId, supplierId, page, size, sort);
    }

    @GetMapping("/lookup")
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Operation(summary = "Interpretar un código base o completo (ej. SOF-001-3P-NOG-PRE)")
    public LookupResult lookup(@RequestParam String code) {
        return service.lookup(code);
    }

    @GetMapping("/next-code")
    @PreAuthorize("hasAnyAuthority('PRODUCTS_CREATE','PRODUCTS_UPDATE')")
    @Operation(summary = "Siguiente código base sugerido para una categoría")
    public Map<String, String> nextCode(@RequestParam Long categoryId) {
        return Map.of("code", service.nextBaseCode(categoryId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRODUCTS_CREATE')")
    public ProductDetail create(@Valid @RequestBody ProductRequest req) {
        return service.create(req);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Operation(summary = "Detalle del producto (costos sólo con COSTS_VIEW)")
    public ProductDetail get(@PathVariable Long id) {
        return service.get(id);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    public ProductDetail update(@PathVariable Long id, @Valid @RequestBody ProductRequest req) {
        return service.update(id, req);
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRODUCTS_CREATE')")
    public ProductDetail duplicate(@PathVariable Long id, @Valid @RequestBody(required = false) DuplicateRequest req) {
        return service.duplicate(id, req);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('PRODUCTS_ARCHIVE')")
    public ProductDetail status(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        return service.setStatus(id, req.active());
    }

    @GetMapping("/{id}/attributes")
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Operation(summary = "Datos para el configurador: tamaños, características y opciones activas")
    public ConfiguratorData configurator(@PathVariable Long id) {
        return service.configurator(id);
    }

    @GetMapping("/{id}/variants")
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Operation(summary = "Configuraciones ya utilizadas (generadas bajo demanda)")
    public PageResponse<VariantDto> variants(@PathVariable Long id, @RequestParam(required = false) Integer page,
                                             @RequestParam(required = false) Integer size) {
        return service.variants(id, page, size);
    }

    @PutMapping("/{id}/sizes")
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    @Operation(summary = "Definir tamaños comerciales")
    public ProductDetail sizes(@PathVariable Long id, @Valid @RequestBody SizesRequest req) {
        return service.replaceSizes(id, req);
    }

    @PutMapping("/{id}/components")
    @PreAuthorize("hasAuthority('PRICING_MANAGE')")
    @Operation(summary = "Desglose del costo base por componentes")
    public ProductDetail components(@PathVariable Long id, @Valid @RequestBody ComponentsRequest req) {
        return service.replaceComponents(id, req);
    }

    @PutMapping("/{id}/attributes")
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    @Operation(summary = "Características y opciones permitidas del producto")
    public ProductDetail attributes(@PathVariable Long id, @Valid @RequestBody AttributesRequest req) {
        return service.replaceAttributes(id, req);
    }

    @PutMapping("/{id}/consumptions")
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    @Operation(summary = "Consumos de material por característica y tamaño")
    public ProductDetail consumptions(@PathVariable Long id, @Valid @RequestBody ConsumptionsRequest req) {
        return service.replaceConsumptions(id, req);
    }

    @PutMapping("/{id}/constraints")
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    @Operation(summary = "Combinaciones no permitidas")
    public ProductDetail constraints(@PathVariable Long id, @Valid @RequestBody ConstraintsRequest req) {
        return service.replaceConstraints(id, req);
    }

    @PutMapping("/{id}/suppliers")
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    public ProductDetail suppliers(@PathVariable Long id, @Valid @RequestBody SuppliersRequest req) {
        return service.replaceSuppliers(id, req);
    }

    @PostMapping("/{id}/images")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    @Operation(summary = "Asociar una fotografía previamente subida (POST /files/upload)")
    public ProductDetail addImage(@PathVariable Long id, @Valid @RequestBody ImageRequest req) {
        return service.addImage(id, req);
    }

    @PatchMapping("/{id}/images/{imageId}")
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    public ProductDetail updateImage(@PathVariable Long id, @PathVariable Long imageId, @Valid @RequestBody ImageUpdateRequest req) {
        return service.updateImage(id, imageId, req);
    }

    @DeleteMapping("/{id}/images/{imageId}")
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    public ProductDetail removeImage(@PathVariable Long id, @PathVariable Long imageId) {
        return service.removeImage(id, imageId);
    }
}
