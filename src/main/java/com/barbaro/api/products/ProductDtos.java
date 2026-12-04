package com.barbaro.api.products;

import com.barbaro.api.files.FileService;
import com.barbaro.api.pricing.PricingModel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class ProductDtos {
    private ProductDtos() {}

    /** unitPrice: precio comercial calculado a medidas originales (null si la configuración está incompleta). */
    /**
     * costMethod/priceMethod: modalidades de costo y precio. totalCost sólo con COSTS_VIEW (null si hay costos pendientes).
     * configStatus: READY, COST_PENDING (precio conocido, costo pendiente), PRICE_PENDING (no se puede cotizar).
     */
    public record ProductListItem(Long id, String baseCode, Long categoryId, String categoryName, boolean active,
                                  FileService.FileDto mainImage, String dimensionsText, String manufacturingTimeText,
                                  int materialsCount, boolean customDimensionsEnabled, BigDecimal unitPrice, boolean priceReady,
                                  Instant updatedAt, PricingModel.CostMethod costMethod, PricingModel.PriceMethod priceMethod,
                                  boolean costKnown, BigDecimal totalCost, String configStatus, int costItemsCount) {}

    public record ImageDto(Long id, FileService.FileDto file, boolean main, int sortOrder, String caption) {}

    public record SupplierLinkDto(Long supplierId, String supplierName, BigDecimal cost, Integer leadTimeDays, String notes) {}

    /** unitPrice/amount/ruleSummary/productCost sólo con COSTS_VIEW. costBasis PER_PRODUCT: precio del carpintero por mueble. */
    public record ProductMaterialDto(Long id, Long materialId, String name, Long materialTypeId, String materialTypeName,
                                     String unitCode, BigDecimal quantity, PricingModel.Scaling scaling, boolean materialActive,
                                     PricingModel.CostBasis costBasis, BigDecimal productCost,
                                     String priceStatus, BigDecimal unitPrice, BigDecimal amount, String ruleSummary,
                                     FileService.FileDto image, PricingModel.MaterialCostMode costMode, Long includedInCostItemId,
                                     boolean counted) {}

    /** Concepto de "Presupuestos y costos de fabricación" (sólo con COSTS_VIEW). total = amount × quantity (escalado si aplica). */
    public record CostItemDto(Long id, String concept, Long supplierId, String supplierName, Long materialId, String materialName,
                              PricingModel.CostItemType costType, BigDecimal amount, BigDecimal quantity, BigDecimal total,
                              PricingModel.ItemScaling scaling, java.time.LocalDate budgetDate, String budgetReference,
                              String validationStatus, String sourceReference, String notes, boolean active, int sortOrder) {}

    /** supplierReferenceCost sólo con COSTS_VIEW. */
    public record CustomDimensionsConfig(boolean enabled, PricingModel.Dimension referenceDimension, BigDecimal originalMeasure,
                                         PricingModel.AdjustmentMethod adjustmentMethod, PricingModel.ReferenceSource referenceCostSource,
                                         BigDecimal supplierReferenceCost, BigDecimal minMeasure, BigDecimal maxMeasure) {}

    /** Costos sólo con COSTS_VIEW; el precio comercial calculado es visible para ventas. */
    public record PricingSummary(boolean valid, List<PricingModel.Issue> errors, BigDecimal unitPrice, BigDecimal materialsCost,
                                 BigDecimal manufacturingCost, BigDecimal totalCost, String markupStrategy, BigDecimal markupPercent,
                                 List<PricingModel.Issue> warnings, boolean costKnown, BigDecimal costItemsCost, BigDecimal packagingCost,
                                 BigDecimal freightCost, BigDecimal logisticsCost, BigDecimal suggestedPrice, BigDecimal manualPrice,
                                 PricingModel.PriceSource priceSource, BigDecimal estimatedProfit, BigDecimal estimatedMarkupPercent,
                                 BigDecimal estimatedMarginPercent) {}

    /** Referencia histórica previa a la segunda iteración (sólo lectura, sólo con COSTS_VIEW). */
    public record LegacyReference(String name, BigDecimal baseCost, BigDecimal fixedPrice) {}

    public record ProductDetail(Long id, String baseCode, Long categoryId, String categoryName, String categoryCode, boolean active,
                                Integer manufacturingTimeValue, Integer manufacturingTimeMax, Product.TimeUnit manufacturingTimeUnit,
                                String manufacturingTimeText, String internalNotes, String dimensionUnit, BigDecimal length,
                                BigDecimal width, BigDecimal height, BigDecimal diameter, String specialDimensions,
                                String dimensionsText, String markupStrategy, BigDecimal markupPercent, BigDecimal packagingCost,
                                String packagingMode, BigDecimal freightCost, String freightMode, CustomDimensionsConfig customDimensions,
                                List<ProductMaterialDto> materials, List<ImageDto> images, List<SupplierLinkDto> suppliers,
                                PricingSummary pricing, List<String> setupWarnings, LegacyReference legacy, boolean costsVisible,
                                Instant createdAt, Instant updatedAt, String createdByName, String updatedByName, Long version,
                                PricingModel.CostMethod costMethod, PricingModel.PriceMethod priceMethod, BigDecimal manualPrice,
                                String manualPriceSource, BigDecimal logisticsCost, String logisticsMode, String costValidation,
                                String economicSource, List<CostItemDto> costItems) {}

    /**
     * costBasis: PER_UNIT (cantidad × precio del material) o PER_PRODUCT (precio del carpintero por este mueble).
     * Si se omite, se usa el del tipo de material. quantity sólo aplica a PER_UNIT; productCost sólo a PER_PRODUCT
     * (vacío = pendiente).
     */
    public record MaterialItem(@NotNull(message = "Selecciona el material.") Long materialId,
                               @DecimalMin(value = "0.0001", message = "La cantidad debe ser mayor a cero.")
                               @Digits(integer = 8, fraction = 4, message = "Usa máximo cuatro decimales.") BigDecimal quantity,
                               PricingModel.Scaling scaling,
                               PricingModel.CostBasis costBasis,
                               @DecimalMin(value = "0", message = "El importe no puede ser negativo.")
                               @Digits(integer = 10, fraction = 2, message = "Usa máximo dos decimales.") BigDecimal productCost,
                               PricingModel.MaterialCostMode costMode,
                               Integer includedInCostItemIndex) {
        /** Material por cantidad × precio unitario. */
        public MaterialItem(Long materialId, BigDecimal quantity, PricingModel.Scaling scaling) {
            this(materialId, quantity, scaling, PricingModel.CostBasis.PER_UNIT, null, null, null);
        }

        public MaterialItem(Long materialId, BigDecimal quantity, PricingModel.Scaling scaling, PricingModel.CostBasis costBasis, BigDecimal productCost) {
            this(materialId, quantity, scaling, costBasis, productCost, null, null);
        }
    }

    /**
     * Concepto de presupuesto o costo de fabricación. id: existente (se actualiza) o null (nuevo). amount vacío = pendiente.
     * Si sólo se conoce el proveedor, el concepto por omisión es "Presupuesto de proveedor".
     */
    public record CostItemRequest(Long id,
                                  @Size(max = 200) String concept,
                                  Long supplierId,
                                  Long materialId,
                                  PricingModel.CostItemType costType,
                                  @DecimalMin(value = "0", message = "El importe no puede ser negativo.")
                                  @Digits(integer = 10, fraction = 2, message = "Usa máximo dos decimales.") BigDecimal amount,
                                  @DecimalMin(value = "0.0001", message = "La cantidad debe ser mayor a cero.")
                                  @Digits(integer = 8, fraction = 4, message = "Usa máximo cuatro decimales.") BigDecimal quantity,
                                  PricingModel.ItemScaling scaling,
                                  java.time.LocalDate budgetDate,
                                  @Size(max = 120) String budgetReference,
                                  @Size(max = 500) String notes,
                                  Boolean active) {}

    public record ProductRequest(
            @Size(max = 40) String baseCode,
            @NotNull(message = "Selecciona la categoría.") Long categoryId,
            Boolean active,
            @Min(value = 1, message = "El tiempo debe ser mayor a cero.") @Max(999) Integer manufacturingTimeValue,
            @Min(value = 1, message = "El tiempo debe ser mayor a cero.") @Max(999) Integer manufacturingTimeMax,
            Product.TimeUnit manufacturingTimeUnit,
            @Size(max = 2000) String internalNotes,
            @Pattern(regexp = "cm|mm|m|in", message = "Unidad no válida.") String dimensionUnit,
            @DecimalMin(value = "0", message = "Las medidas no pueden ser negativas.") BigDecimal length,
            @DecimalMin(value = "0", message = "Las medidas no pueden ser negativas.") BigDecimal width,
            @DecimalMin(value = "0", message = "Las medidas no pueden ser negativas.") BigDecimal height,
            @DecimalMin(value = "0", message = "Las medidas no pueden ser negativas.") BigDecimal diameter,
            @Size(max = 500) String specialDimensions,
            @Pattern(regexp = "MARKUP_ON_COST|MARGIN_ON_SALE", message = "Estrategia no válida.") String markupStrategy,
            @DecimalMin("0") @DecimalMax("1000") BigDecimal markupPercent,
            @DecimalMin(value = "0", message = "El embalaje no puede ser negativo.") BigDecimal packagingCost,
            @Pattern(regexp = "IN_COST|SEPARATE_CHARGE|ABSORBED") String packagingMode,
            @DecimalMin(value = "0", message = "El flete no puede ser negativo.") BigDecimal freightCost,
            @Pattern(regexp = "IN_COST|SEPARATE_CHARGE|ABSORBED") String freightMode,
            Boolean customDimensionsEnabled,
            PricingModel.Dimension referenceDimension,
            PricingModel.AdjustmentMethod adjustmentMethod,
            PricingModel.ReferenceSource referenceCostSource,
            @DecimalMin(value = "0.01", message = "El costo del proveedor debe ser mayor a cero.") BigDecimal supplierReferenceCost,
            @DecimalMin(value = "0", message = "La medida mínima no puede ser negativa.") BigDecimal customMinMeasure,
            @DecimalMin(value = "0", message = "La medida máxima no puede ser negativa.") BigDecimal customMaxMeasure,
            @Valid List<MaterialItem> materials,
            Long version,
            PricingModel.CostMethod costMethod,
            PricingModel.PriceMethod priceMethod,
            @DecimalMin(value = "0.01", message = "El precio de venta debe ser mayor a cero.")
            @Digits(integer = 10, fraction = 2, message = "Usa máximo dos decimales.") BigDecimal manualPrice,
            @Pattern(regexp = "MANUAL|SUGGESTED|CATALOG|FILE", message = "Origen no válido.") String manualPriceSource,
            @DecimalMin(value = "0", message = "El flete y embalaje no puede ser negativo.") BigDecimal logisticsCost,
            @Pattern(regexp = "IN_COST|SEPARATE_CHARGE|ABSORBED") String logisticsMode,
            @Valid List<CostItemRequest> costItems) {
        /** Formato anterior (sin métodos de costo/precio): los conserva sin cambios. */
        public ProductRequest(String baseCode, Long categoryId, Boolean active, Integer manufacturingTimeValue, Integer manufacturingTimeMax,
                              Product.TimeUnit manufacturingTimeUnit, String internalNotes, String dimensionUnit, BigDecimal length,
                              BigDecimal width, BigDecimal height, BigDecimal diameter, String specialDimensions, String markupStrategy,
                              BigDecimal markupPercent, BigDecimal packagingCost, String packagingMode, BigDecimal freightCost,
                              String freightMode, Boolean customDimensionsEnabled, PricingModel.Dimension referenceDimension,
                              PricingModel.AdjustmentMethod adjustmentMethod, PricingModel.ReferenceSource referenceCostSource,
                              BigDecimal supplierReferenceCost, BigDecimal customMinMeasure, BigDecimal customMaxMeasure,
                              List<MaterialItem> materials, Long version) {
            this(baseCode, categoryId, active, manufacturingTimeValue, manufacturingTimeMax, manufacturingTimeUnit, internalNotes,
                    dimensionUnit, length, width, height, diameter, specialDimensions, markupStrategy, markupPercent, packagingCost,
                    packagingMode, freightCost, freightMode, customDimensionsEnabled, referenceDimension, adjustmentMethod,
                    referenceCostSource, supplierReferenceCost, customMinMeasure, customMaxMeasure, materials, version,
                    null, null, null, null, null, null, null);
        }
    }

    public record SupplierItem(@NotNull Long supplierId, @DecimalMin("0") BigDecimal cost, @Min(0) Integer leadTimeDays,
                               @Size(max = 300) String notes) {}

    public record SuppliersRequest(@NotNull @Valid List<SupplierItem> suppliers) {}

    public record ImageRequest(@NotNull Long fileId, Boolean main, @Size(max = 200) String caption) {}

    public record ImageUpdateRequest(Boolean main, Integer sortOrder, @Size(max = 200) String caption) {}

    public record DuplicateRequest(@Size(max = 40) String baseCode) {}

    public record StatusRequest(@NotNull Boolean active) {}
}
