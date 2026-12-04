package com.barbaro.api.pricing;

import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import static com.barbaro.api.pricing.PricingDtos.*;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Precios")
public class PricingController {
    private final PricingService service;

    public PricingController(PricingService service) {
        this.service = service;
    }

    @PostMapping("/pricing/calculate")
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Operation(summary = "Calcular el precio de un producto, con medidas originales o personalizadas (costos sólo con COSTS_VIEW)")
    public PricingResponse calculate(@Valid @RequestBody CalculateRequest req) {
        return service.calculate(req);
    }

    @PostMapping("/pricing/calculate-custom-dimensions")
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Operation(summary = "Estimar el precio por cambio de medidas (regla de tres sobre el costo de referencia)")
    public PricingResponse calculateCustom(@Valid @RequestBody CalculateRequest req) {
        if (req.customDimensions() == null) throw ApiException.field("customDimensions", "Indica las medidas solicitadas.");
        return service.calculate(req);
    }

    @GetMapping("/pricing/configurator/{productId}")
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Operation(summary = "Configuración para personalizar el producto al cotizar: mano de obra fija (bloqueada), opciones habilitadas y materiales compatibles")
    public ConfiguratorDto configurator(@PathVariable Long productId) {
        return service.configurator(productId, false);
    }

    @PostMapping("/pricing/composition-preview")
    @PreAuthorize("hasAuthority('COSTS_VIEW')")
    @Operation(summary = "Vista previa del costo de una composición de materiales (ficha de producto)")
    public CompositionPreview preview(@Valid @RequestBody CompositionPreviewRequest req) {
        return service.preview(req);
    }

    @GetMapping("/pricing/rules")
    @PreAuthorize("hasAuthority('PRICING_VIEW')")
    public PageResponse<RuleDto> rules(@RequestParam(required = false) String q, @RequestParam(required = false) Long productId,
                                       @RequestParam(required = false) Boolean active, @RequestParam(required = false) Long materialId,
                                       @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                       @RequestParam(required = false) String sort) {
        return service.listRules(q, productId, active, materialId, page, size, sort);
    }

    @GetMapping("/pricing/rules/{id}")
    @PreAuthorize("hasAuthority('PRICING_VIEW')")
    public RuleDto rule(@PathVariable Long id) {
        return service.getRule(id);
    }

    @PostMapping("/pricing/rules")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRICING_MANAGE')")
    @Operation(summary = "Crear regla de precio de un material (una activa por material y alcance)")
    public RuleDto createRule(@Valid @RequestBody RuleRequest req) {
        return service.createRule(req);
    }

    @PatchMapping("/pricing/rules/{id}")
    @PreAuthorize("hasAuthority('PRICING_MANAGE')")
    public RuleDto updateRule(@PathVariable Long id, @Valid @RequestBody RuleRequest req) {
        return service.updateRule(id, req);
    }
}
