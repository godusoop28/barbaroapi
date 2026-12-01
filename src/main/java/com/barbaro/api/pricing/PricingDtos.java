package com.barbaro.api.pricing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static com.barbaro.api.pricing.PricingModel.*;

public final class PricingDtos {
    private PricingDtos() {}

    public record SelectionRequest(@NotNull Long attributeId, Long optionId) {}

    public record CalculateRequest(@NotNull(message = "Selecciona un producto.") Long productId,
                                   Long sizeId,
                                   @Valid List<SelectionRequest> selections,
                                   @Min(value = 1, message = "La cantidad debe ser al menos 1.") @Max(10000) Integer quantity,
                                   DiscountType discountType,
                                   @DecimalMin(value = "0", message = "El descuento no puede ser negativo.") BigDecimal discountValue) {}

    /** Detalle de costos: sólo para usuarios con COSTS_VIEW. Utilidad: sólo con PROFITS_VIEW. */
    public record CostDetail(PricingMode pricingMode, BigDecimal baseCost, BigDecimal substitutions, BigDecimal increments,
                             BigDecimal manufacturingCost, BigDecimal packagingCost, ChargeMode packagingMode,
                             BigDecimal freightCost, ChargeMode freightMode, BigDecimal costForPrice, BigDecimal totalCost,
                             MarkupStrategy markupStrategy, BigDecimal markupPercent, BigDecimal estimatedProfit,
                             BigDecimal estimatedMarginPercent) {}

    public record SelectedOptionDto(Long attributeId, String attributeName, Long optionId, String optionCode, String optionName) {}

    public record PricingResponse(boolean valid, List<Issue> errors, List<Issue> warnings, Long productId, String productName,
                                  String baseCode, String configCode, Long sizeId, String sizeName,
                                  List<SelectedOptionDto> selections, BigDecimal unitPrice, int quantity, BigDecimal grossAmount,
                                  BigDecimal discountAmount, BigDecimal netAmount, BigDecimal taxRate, BigDecimal taxAmount,
                                  BigDecimal total, BigDecimal separateFreight, BigDecimal separatePackaging,
                                  List<Step> steps, CostDetail cost) {}

    public record RuleDto(Long id, String name, String description, TargetType targetType, Long optionId, Long materialId,
                          Long gradeId, String targetName, String targetGroup, Long productId, String productName,
                          Long sizeId, String sizeName, RuleType ruleType, BaseType baseType, ComponentType componentType,
                          BigDecimal value, String unitCode, int priority, boolean stackable, boolean active,
                          String summary, Instant updatedAt, Long version) {}

    public record RuleRequest(@NotBlank(message = "Escribe un nombre para la regla.") @Size(max = 150) String name,
                              @Size(max = 500) String description,
                              @NotNull(message = "Indica a qué se aplica la regla.") TargetType targetType,
                              Long optionId, Long materialId, Long gradeId,
                              Long productId, Long sizeId,
                              @NotNull(message = "Selecciona el tipo de regla.") RuleType ruleType,
                              BaseType baseType,
                              ComponentType componentType,
                              @NotNull(message = "Indica el valor.") @DecimalMin(value = "0", message = "El valor no puede ser negativo.") BigDecimal value,
                              String unitCode,
                              Integer priority,
                              Boolean stackable,
                              Boolean active,
                              Long version) {}

    public record OverrideDto(Long id, Long productId, String configCode, String priceType, BigDecimal amount, String reason,
                              boolean active, Instant createdAt) {}

    public record OverrideRequest(@NotNull(message = "Indica la configuración.") @Valid CalculateRequest configuration,
                                  @NotNull PricingOverride.PriceType priceType,
                                  @NotNull @DecimalMin("0") BigDecimal amount,
                                  @NotBlank(message = "Escribe el motivo.") @Size(max = 300) String reason) {}
}
