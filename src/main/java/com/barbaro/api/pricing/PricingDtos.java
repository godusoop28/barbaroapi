package com.barbaro.api.pricing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static com.barbaro.api.pricing.PricingModel.*;

public final class PricingDtos {
    private PricingDtos() {}

    /** Medidas solicitadas por el cliente. Basta con la dimensión de referencia del producto. */
    public record CustomDimensionsRequest(@Pattern(regexp = "mm|cm|m|in", message = "Unidad no válida.") String unit,
                                          @DecimalMin(value = "0", message = "Las medidas no pueden ser negativas.") BigDecimal length,
                                          @DecimalMin(value = "0", message = "Las medidas no pueden ser negativas.") BigDecimal width,
                                          @DecimalMin(value = "0", message = "Las medidas no pueden ser negativas.") BigDecimal height,
                                          @DecimalMin(value = "0", message = "Las medidas no pueden ser negativas.") BigDecimal diameter) {
        public CustomRequest toModel() {
            return new CustomRequest(unit, length, width, height, diameter);
        }
    }

    public record CalculateRequest(@NotNull(message = "Selecciona un producto.") Long productId,
                                   @Min(value = 1, message = "La cantidad debe ser al menos 1.") @Max(10000) Integer quantity,
                                   DiscountType discountType,
                                   @DecimalMin(value = "0", message = "El descuento no puede ser negativo.") BigDecimal discountValue,
                                   Boolean applyTax,
                                   @Valid CustomDimensionsRequest customDimensions) {}

    /** Información de medidas especiales visible para ventas (sin costos). */
    public record CustomDimensionsDto(Dimension referenceDimension, String unit, BigDecimal originalMeasure, BigDecimal requestedMeasure,
                                      BigDecimal factor, AdjustmentMethod method, String originalDimensionsText,
                                      String requestedDimensionsText, Dims requestedDimensions) {}

    /** Detalle de costos: sólo para usuarios con COSTS_VIEW. Utilidad: sólo con PROFITS_VIEW. */
    public record CostDetail(BigDecimal materialsCost, BigDecimal manufacturingCost, BigDecimal packagingCost, ChargeMode packagingMode,
                             BigDecimal freightCost, ChargeMode freightMode, BigDecimal costForPrice, BigDecimal totalCost,
                             MarkupStrategy markupStrategy, BigDecimal markupPercent, BigDecimal estimatedProfit,
                             BigDecimal estimatedMarginPercent, List<MaterialResult> materials, ReferenceSource referenceSource,
                             BigDecimal referenceCost, BigDecimal adjustedCost, BigDecimal costDifference) {}

    public record PricingResponse(boolean valid, List<Issue> errors, List<Issue> warnings, Long productId, String baseCode,
                                  String categoryName, String dimensionsText, String manufacturingTimeText,
                                  CustomDimensionsDto customDimensions, BigDecimal originalUnitPrice, BigDecimal unitPrice,
                                  BigDecimal priceDifference, int quantity, BigDecimal grossAmount, BigDecimal discountAmount,
                                  BigDecimal netAmount, boolean applyTax, BigDecimal taxRate, BigDecimal taxAmount, BigDecimal total,
                                  BigDecimal separateFreight, BigDecimal separatePackaging, List<Step> steps, CostDetail cost,
                                  String notice) {}

    // ---------------------------------------------------------------- vista previa de composición (ficha de producto)

    public record CompositionItem(@NotNull(message = "Selecciona el material.") Long materialId,
                                  @DecimalMin(value = "0.0001", message = "La cantidad debe ser mayor a cero.")
                                  @Digits(integer = 8, fraction = 4, message = "Usa máximo cuatro decimales.") BigDecimal quantity,
                                  Scaling scaling, CostBasis costBasis,
                                  @DecimalMin(value = "0", message = "El precio del carpintero no puede ser negativo.") BigDecimal productCost) {}

    public record CompositionPreviewRequest(Long productId,
                                            @NotNull @Valid List<CompositionItem> materials,
                                            @DecimalMin("0") BigDecimal packagingCost, ChargeMode packagingMode,
                                            @DecimalMin("0") BigDecimal freightCost, ChargeMode freightMode,
                                            MarkupStrategy markupStrategy, @DecimalMin("0") @DecimalMax("1000") BigDecimal markupPercent) {}

    public record CompositionPreview(boolean valid, List<Issue> errors, List<MaterialResult> materials, int materialsCount,
                                     BigDecimal materialsCost, BigDecimal manufacturingCost, BigDecimal totalCost,
                                     MarkupStrategy markupStrategy, BigDecimal markupPercent, BigDecimal unitPrice) {}

    // ---------------------------------------------------------------- reglas por material

    public record RuleDto(Long id, String name, String description, TargetType targetType, Long materialId, String materialName,
                          String materialTypeName, String materialUnitCode, BigDecimal materialUnitPrice, Long productId,
                          String productCode, RuleType ruleType, BaseType baseType, BigDecimal value, BigDecimal referencePrice,
                          String unitCode, boolean active, boolean legacy, String summary, Instant updatedAt, Long version) {}

    public record RuleRequest(@NotBlank(message = "Escribe un nombre para la regla.") @Size(max = 150) String name,
                              @Size(max = 500) String description,
                              @NotNull(message = "Selecciona el material al que aplica.") Long materialId,
                              Long productId,
                              @NotNull(message = "Selecciona el tipo de regla.") RuleType ruleType,
                              BaseType baseType,
                              @NotNull(message = "Indica el valor.") @DecimalMin(value = "0", message = "El valor no puede ser negativo.") BigDecimal value,
                              @DecimalMin(value = "0.0001", message = "El precio de referencia debe ser mayor a cero.") BigDecimal referencePrice,
                              Boolean active,
                              Long version) {}
}
