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

    /** Material elegido para una opción personalizable del producto. */
    public record SelectionRequest(@NotNull(message = "Indica la opción.") Long optionId,
                                   @NotNull(message = "Selecciona el material.") Long materialId) {}

    /**
     * Personalización de una partida (sólo para la cotización; nunca modifica el producto).
     * replacementMaterialId: sustituye el material (p. ej. otra tela) — se reemplaza su costo, no se suman ambos.
     * quantity: consumo ajustado (sustituye la estimación proporcional).
     */
    public record MaterialOverride(@NotNull(message = "Indica el material.") Long materialId, Long replacementMaterialId,
                                   @DecimalMin(value = "0.0001", message = "El consumo debe ser mayor a cero.")
                                   @Digits(integer = 8, fraction = 4, message = "Usa máximo cuatro decimales.") BigDecimal quantity) {}

    /** Importe de un concepto de presupuesto capturado sólo para la partida. */
    public record CostItemOverride(@NotNull(message = "Indica el concepto.") Long costItemId,
                                   @NotNull(message = "Indica el importe.") @DecimalMin(value = "0", message = "El importe no puede ser negativo.")
                                   @Digits(integer = 10, fraction = 2, message = "Usa máximo dos decimales.") BigDecimal amount) {}

    /**
     * customPriceMode: con precio manual y medidas especiales, cómo se obtiene el precio (recalcular, proporcional o especial).
     * specialUnitPrice: precio especial sin IVA (requiere autorización).
     */
    public record LineOverrides(@Valid List<MaterialOverride> materials, @Valid List<CostItemOverride> costItems,
                                CustomPriceMode customPriceMode,
                                @DecimalMin(value = "0.01", message = "El precio especial debe ser mayor a cero.")
                                @Digits(integer = 10, fraction = 2, message = "Usa máximo dos decimales.") BigDecimal specialUnitPrice) {
        public boolean isEmpty() {
            return (materials == null || materials.isEmpty()) && (costItems == null || costItems.isEmpty())
                    && customPriceMode == null && specialUnitPrice == null;
        }
    }

    /**
     * overrides: personalización de materiales y presupuestos de la partida.
     * selections: material elegido por opción (las no indicadas usan su predeterminado).
     * freightAmount / packagingAmount: importe ajustado en la partida; sólo si el producto lo permite (null = el del producto).
     */
    public record CalculateRequest(@NotNull(message = "Selecciona un producto.") Long productId,
                                   @Min(value = 1, message = "La cantidad debe ser al menos 1.") @Max(10000) Integer quantity,
                                   DiscountType discountType,
                                   @DecimalMin(value = "0", message = "El descuento no puede ser negativo.") BigDecimal discountValue,
                                   Boolean applyTax,
                                   @Valid CustomDimensionsRequest customDimensions,
                                   @Valid LineOverrides overrides,
                                   @Valid @Size(max = 50) List<SelectionRequest> selections,
                                   @DecimalMin(value = "0", message = "El flete no puede ser negativo.") BigDecimal freightAmount,
                                   @DecimalMin(value = "0", message = "El emplaye no puede ser negativo.") BigDecimal packagingAmount) {
        public CalculateRequest(Long productId, Integer quantity, DiscountType discountType, BigDecimal discountValue, Boolean applyTax,
                                CustomDimensionsRequest customDimensions) {
            this(productId, quantity, discountType, discountValue, applyTax, customDimensions, null, null, null, null);
        }
        public CalculateRequest(Long productId, Integer quantity, DiscountType discountType, BigDecimal discountValue, Boolean applyTax,
                                CustomDimensionsRequest customDimensions, LineOverrides overrides) {
            this(productId, quantity, discountType, discountValue, applyTax, customDimensions, overrides, null, null, null);
        }
        public CalculateRequest(Long productId, Integer quantity, DiscountType discountType, BigDecimal discountValue, Boolean applyTax,
                                CustomDimensionsRequest customDimensions, List<SelectionRequest> selections, BigDecimal freightAmount,
                                BigDecimal packagingAmount) {
            this(productId, quantity, discountType, discountValue, applyTax, customDimensions, null, selections, freightAmount, packagingAmount);
        }
    }
    /** Mano de obra fija aplicada (importe sólo con COSTS_VIEW). */
    public record LaborLineDto(LaborConcept concept, String label, String supplierName, BigDecimal amount, boolean pending) {}

    /** Opción elegida en la partida. unitPrice/amount sólo con COSTS_VIEW. */
    public record OptionLineDto(Long optionId, OptionKind kind, String label, Long materialId, String materialName, String typeName,
                                BigDecimal quantity, String unitCode, BigDecimal unitPrice, BigDecimal amount, boolean pending) {}

    /** Flete o emplaye de la partida. amount: visible si es cargo independiente o con COSTS_VIEW. */
    public record ChargeDto(ChargeMode mode, BigDecimal amount, BigDecimal productAmount, boolean adjustable, boolean adjusted, String description) {}

    /** Información de medidas especiales visible para ventas (sin costos). */
    public record CustomDimensionsDto(Dimension referenceDimension, String unit, BigDecimal originalMeasure, BigDecimal requestedMeasure,
                                      BigDecimal factor, AdjustmentMethod method, String originalDimensionsText,
                                      String requestedDimensionsText, Dims requestedDimensions) {}

    /** Detalle de costos: sólo para usuarios con COSTS_VIEW. Utilidad: sólo con PROFITS_VIEW. */
    public record CostDetail(BigDecimal materialsCost, BigDecimal manufacturingCost, BigDecimal packagingCost, ChargeMode packagingMode,
                             BigDecimal freightCost, ChargeMode freightMode, BigDecimal costForPrice, BigDecimal totalCost,
                             MarkupStrategy markupStrategy, BigDecimal markupPercent, BigDecimal estimatedProfit,
                             BigDecimal estimatedMarginPercent, List<MaterialResult> materials, ReferenceSource referenceSource,
                             BigDecimal referenceCost, BigDecimal adjustedCost, BigDecimal costDifference,
                             CostMethod costMethod, boolean costKnown, List<CostItemResult> costItems, BigDecimal costItemsCost,
                             BigDecimal logisticsCost, ChargeMode logisticsMode, BigDecimal suggestedPrice,
                             BigDecimal estimatedMarkupPercent) {}

    public record PricingResponse(boolean valid, List<Issue> errors, List<Issue> warnings, Long productId, String baseCode,
                                  String categoryName, String dimensionsText, String manufacturingTimeText,
                                  CustomDimensionsDto customDimensions, BigDecimal originalUnitPrice, BigDecimal unitPrice,
                                  BigDecimal priceDifference, int quantity, BigDecimal grossAmount, BigDecimal discountAmount,
                                  BigDecimal netAmount, boolean applyTax, BigDecimal taxRate, BigDecimal taxAmount, BigDecimal total,
                                  BigDecimal separateFreight, BigDecimal separatePackaging, List<Step> steps, CostDetail cost,
                                  String notice, PriceMethod priceMethod, PriceSource priceSource, BigDecimal manualPrice,
                                  List<MaterialChoice> materials, List<CostItemChoice> costItems,
                                  PricingMode pricingMode, BigDecimal basePrice, BigDecimal personalizationAdjustment,
                                  List<LaborLineDto> labor, BigDecimal laborTotal, List<OptionLineDto> options,
                                  ChargeDto freight, ChargeDto packaging, boolean costsVisible) {}

    /** Materiales de la partida (visibles para ventas: sin costos) para elegir sustitutos y consumos. */
    public record MaterialChoice(Long materialId, String name, String typeName, Long materialTypeId, String unitCode,
                                 BigDecimal quantity, MaterialCostMode costMode, String note) {}

    /** Conceptos de presupuesto de la partida (sólo con COSTS_VIEW). */
    public record CostItemChoice(Long id, String concept, String supplierName, BigDecimal amount, ItemScaling scaling,
                                 boolean overridden) {}

    // ---------------------------------------------------------------- configurador para cotizar

    /** Material elegible en una opción. unitPrice/amount sólo con COSTS_VIEW; priceDelta es comercial (vs. predeterminado, sin IVA). */
    public record CandidateDto(Long materialId, String name, Long typeId, String typeName, com.barbaro.api.files.FileService.FileDto image,
                               String unitCode, BigDecimal unitPrice, BigDecimal amount, BigDecimal priceDelta, boolean isDefault,
                               boolean pending, String pendingReason) {}

    public record ConfiguratorOptionDto(Long id, OptionKind kind, String label, OptionPricing pricing, BigDecimal quantity, String unitCode,
                                        boolean required, Long defaultMaterialId, List<CandidateDto> candidates) {}

    public record ConfiguratorDto(Long productId, String baseCode, String categoryName, String dimensionsText, String manufacturingTimeText,
                                  com.barbaro.api.files.FileService.FileDto image, PricingMode pricingMode, BigDecimal basePrice,
                                  List<LaborLineDto> labor, BigDecimal laborTotal, List<ConfiguratorOptionDto> options,
                                  ChargeDto freight, ChargeDto packaging, boolean defaultValid, List<Issue> defaultErrors,
                                  BigDecimal defaultUnitPrice, boolean costsVisible, boolean active) {}

    // ---------------------------------------------------------------- vista previa de composición (ficha de producto)

    /** includedInCostItemIndex: posición (0..n) del concepto de costItems que ya incluye este material. */
    public record CompositionItem(@NotNull(message = "Selecciona el material.") Long materialId,
                                  @DecimalMin(value = "0.0001", message = "La cantidad debe ser mayor a cero.")
                                  @Digits(integer = 8, fraction = 4, message = "Usa máximo cuatro decimales.") BigDecimal quantity,
                                  Scaling scaling, CostBasis costBasis,
                                  @DecimalMin(value = "0", message = "El importe no puede ser negativo.") BigDecimal productCost,
                                  MaterialCostMode costMode, Integer includedInCostItemIndex) {}

    /** Concepto de presupuesto en la vista previa del formulario. */
    public record CostItemDraft(@Size(max = 200) String concept, Long supplierId, CostItemType costType,
                                @DecimalMin(value = "0", message = "El importe no puede ser negativo.") BigDecimal amount,
                                @DecimalMin(value = "0.0001", message = "La cantidad debe ser mayor a cero.") BigDecimal quantity,
                                ItemScaling scaling) {}

    public record PreviewLabor(@NotNull LaborConcept concept, @Size(max = 120) String label,
                               @DecimalMin(value = "0", message = "La mano de obra no puede ser negativa.") BigDecimal amount) {}

    /** Opción con su material predeterminado (y su importe por mueble si se costea así). */
    public record PreviewOption(@NotNull OptionKind kind, @Size(max = 80) String label, @NotNull OptionPricing pricing,
                                @DecimalMin(value = "0") BigDecimal quantity, Scaling scaling, Long defaultMaterialId,
                                @DecimalMin(value = "0") BigDecimal defaultProductCost) {}

    public record CompositionPreviewRequest(Long productId,
                                            @NotNull @Valid List<CompositionItem> materials,
                                            @DecimalMin("0") BigDecimal packagingCost, ChargeMode packagingMode,
                                            @DecimalMin("0") BigDecimal freightCost, ChargeMode freightMode,
                                            MarkupStrategy markupStrategy, @DecimalMin("0") @DecimalMax("1000") BigDecimal markupPercent,
                                            CostMethod costMethod, PriceMethod priceMethod, @DecimalMin("0") BigDecimal manualPrice,
                                            @DecimalMin("0") BigDecimal logisticsCost, ChargeMode logisticsMode,
                                            @Valid List<CostItemDraft> costItems,
                                            @Valid List<PreviewLabor> labor, @Valid List<PreviewOption> options,
                                            PricingMode pricingMode, @DecimalMin("0") BigDecimal basePrice) {}

    /**
     * Resumen económico del formulario: costo de fabricación (interno) separado del precio comercial.
     * profit/margen sólo con PROFITS_VIEW. unitPrice: precio de la configuración predeterminada (sin IVA).
     */
    public record CompositionPreview(boolean valid, List<Issue> errors, List<MaterialResult> materials, int materialsCount,
                                     BigDecimal materialsCost, BigDecimal manufacturingCost, BigDecimal totalCost,
                                     MarkupStrategy markupStrategy, BigDecimal markupPercent, BigDecimal unitPrice,
                                     List<Issue> warnings, CostMethod costMethod, PriceMethod priceMethod, boolean costKnown,
                                     List<CostItemResult> costItems, BigDecimal costItemsCost, BigDecimal logisticsCost,
                                     BigDecimal packagingCost, BigDecimal freightCost, BigDecimal suggestedPrice, BigDecimal salePrice,
                                     BigDecimal estimatedProfit, BigDecimal estimatedMarkupPercent, BigDecimal estimatedMarginPercent,
                                     BigDecimal laborCost, BigDecimal optionsCost, List<OptionResult> options,
                                     ChargeMode packagingMode, ChargeMode freightMode, BigDecimal separateCharges,
                                     PricingMode pricingMode, BigDecimal basePrice) {}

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
