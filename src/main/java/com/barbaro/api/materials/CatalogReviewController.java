package com.barbaro.api.materials;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Materiales")
public class CatalogReviewController {
    private final BulkPriceService bulk;
    private final CatalogReviewService review;

    public CatalogReviewController(BulkPriceService bulk, CatalogReviewService review) {
        this.bulk = bulk;
        this.review = review;
    }

    @GetMapping("/material-types/{id}/bulk-price")
    @PreAuthorize("hasAuthority('PRICING_MANAGE') and hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Vista previa de la tarifa general de un tipo de material (no modifica nada)")
    public BulkPriceService.Preview preview(@PathVariable Long id, @RequestParam(required = false) BigDecimal price,
                                            @RequestParam(required = false) String unit) {
        return bulk.preview(id, price, unit);
    }

    @PostMapping("/material-types/{id}/bulk-price")
    @PreAuthorize("hasAuthority('PRICING_MANAGE') and hasAuthority('SETTINGS_MANAGE')")
    @Operation(summary = "Aplica la tarifa general a los materiales del tipo (requiere confirmar el número de afectados)")
    public BulkPriceService.ApplyResult apply(@PathVariable Long id, @Valid @RequestBody BulkPriceService.ApplyRequest req) {
        return bulk.apply(id, req);
    }

    @GetMapping("/materials/review")
    @PreAuthorize("hasAuthority('MATERIALS_MANAGE')")
    @Operation(summary = "Reporte de revisión de materiales: pendientes, ambiguos y notas de migración")
    public CatalogReviewService.MaterialReview materialsReview() {
        return review.materials();
    }

    @GetMapping("/products/consolidation-report")
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Operation(summary = "Posibles productos duplicados por combinación de materiales (informativo)")
    public CatalogReviewService.ConsolidationReport consolidation() {
        return review.products();
    }
}
