package com.barbaro.api.pricing;

import com.barbaro.api.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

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
    @Operation(summary = "Calcular precio de una configuración (desglose de costos sólo con COSTS_VIEW)")
    public PricingResponse calculate(@Valid @RequestBody CalculateRequest req) {
        return service.calculate(req);
    }

    @PostMapping("/pricing/validate-configuration")
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Operation(summary = "Validar una configuración (opciones, combinaciones y reglas)")
    public PricingResponse validate(@Valid @RequestBody CalculateRequest req) {
        return service.calculate(new CalculateRequest(req.productId(), req.sizeId(), req.selections(), 1, null, null));
    }

    @GetMapping("/pricing/rules")
    @PreAuthorize("hasAuthority('PRICING_VIEW')")
    public PageResponse<RuleDto> rules(@RequestParam(required = false) String q,
                                       @RequestParam(required = false) PricingModel.TargetType targetType,
                                       @RequestParam(required = false) Long productId, @RequestParam(required = false) Boolean active,
                                       @RequestParam(required = false) Long optionId, @RequestParam(required = false) Long materialId,
                                       @RequestParam(required = false) Long gradeId,
                                       @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                       @RequestParam(required = false) String sort) {
        return service.listRules(q, targetType, productId, active, optionId, materialId, gradeId, page, size, sort);
    }

    @GetMapping("/pricing/rules/{id}")
    @PreAuthorize("hasAuthority('PRICING_VIEW')")
    public RuleDto rule(@PathVariable Long id) {
        return service.getRule(id);
    }

    @PostMapping("/pricing/rules")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRICING_MANAGE')")
    @Operation(summary = "Crear regla de precio (se rechazan reglas ambiguas)")
    public RuleDto createRule(@Valid @RequestBody RuleRequest req) {
        return service.createRule(req);
    }

    @PatchMapping("/pricing/rules/{id}")
    @PreAuthorize("hasAuthority('PRICING_MANAGE')")
    public RuleDto updateRule(@PathVariable Long id, @Valid @RequestBody RuleRequest req) {
        return service.updateRule(id, req);
    }

    @GetMapping("/products/{id}/pricing-overrides")
    @PreAuthorize("hasAuthority('PRICING_VIEW')")
    public List<OverrideDto> overrides(@PathVariable Long id) {
        return service.listOverrides(id);
    }

    @PostMapping("/products/{id}/pricing-overrides")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRICING_MANAGE')")
    @Operation(summary = "Definir precio o costo especial para una configuración exacta")
    public OverrideDto createOverride(@PathVariable Long id, @Valid @RequestBody OverrideRequest req) {
        return service.createOverride(id, req);
    }

    @DeleteMapping("/products/{id}/pricing-overrides/{overrideId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PRICING_MANAGE')")
    public void deactivateOverride(@PathVariable Long id, @PathVariable Long overrideId) {
        service.deactivateOverride(id, overrideId);
    }
}
