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
    @Operation(summary = "Listar productos por código, categoría, material, proveedor, método de costo o estado (READY, COST_PENDING, PRICE_PENDING)")
    public PageResponse<ProductListItem> list(@RequestParam(required = false) String q, @RequestParam(required = false) Long categoryId,
                                              @RequestParam(required = false) Boolean active, @RequestParam(required = false) Long materialId,
                                              @RequestParam(required = false) Long supplierId,
                                              @RequestParam(required = false) com.barbaro.api.pricing.PricingModel.CostMethod costMethod,
                                              @RequestParam(required = false) String status, @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        return service.list(q, categoryId, active, materialId, supplierId, costMethod, status, page, size, sort);
    }

    @GetMapping("/next-code")
    @PreAuthorize("hasAnyAuthority('PRODUCTS_CREATE','PRODUCTS_UPDATE')")
    @Operation(summary = "Siguiente código sugerido para la categoría")
    public Map<String, String> nextCode(@RequestParam Long categoryId) {
        return Map.of("baseCode", service.nextBaseCode(categoryId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRODUCTS_CREATE')")
    public ProductDetail create(@Valid @RequestBody ProductRequest req) {
        return service.create(req);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    public ProductDetail get(@PathVariable Long id) {
        return service.get(id);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    @Operation(summary = "Editar producto y su composición de materiales")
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

    @PutMapping("/{id}/suppliers")
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
    public ProductDetail suppliers(@PathVariable Long id, @Valid @RequestBody SuppliersRequest req) {
        return service.replaceSuppliers(id, req);
    }

    @PostMapping("/{id}/images")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRODUCTS_UPDATE')")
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
