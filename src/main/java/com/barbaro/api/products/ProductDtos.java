package com.barbaro.api.products;

import com.barbaro.api.files.FileService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class ProductDtos {
    private ProductDtos() {}

    public record ProductListItem(Long id, String baseCode, String name, Long categoryId, String categoryName, boolean active,
                                  FileService.FileDto mainImage, String pricingMode, BigDecimal fixedPrice, int sizesCount,
                                  Integer manufacturingDays, Instant updatedAt) {}

    public record ImageDto(Long id, FileService.FileDto file, boolean main, int sortOrder, String caption) {}

    public record SizeDto(Long id, String code, String name, BigDecimal baseCost, BigDecimal fixedPrice, BigDecimal length,
                          BigDecimal width, BigDecimal height, BigDecimal depth, BigDecimal diameter, int sortOrder,
                          boolean active, String dimensionsText) {}

    public record ComponentDto(Long id, String componentType, String name, BigDecimal cost) {}

    public record AllowedOptionDto(Long optionId, String code, String name, boolean active, boolean optionActive,
                                   String colorHex, FileService.FileDto image, String materialName, String gradeName) {}

    public record ProductAttributeDto(Long id, Long attributeId, String attributeName, String attributeCode, boolean required,
                                      Long defaultOptionId, int sortOrder, boolean affectsPrice, boolean attributeActive,
                                      List<AllowedOptionDto> options) {}

    public record ConsumptionDto(Long id, Long sizeId, String sizeName, Long attributeId, String attributeName, BigDecimal quantity,
                                 String unitCode, boolean includedInBase, Long standardOptionId, String standardOptionName,
                                 String notes) {}

    public record ConstraintDto(Long id, Long optionAId, String optionAName, Long optionBId, String optionBName, Long sizeId,
                                String sizeName, String reason) {}

    public record SupplierLinkDto(Long supplierId, String supplierName, BigDecimal cost, Integer leadTimeDays, String notes) {}

    public record ProductDetail(Long id, String baseCode, String name, Long categoryId, String categoryName, String categoryCode,
                                String description, String commercialDescription, boolean active, Integer manufacturingDays,
                                String internalNotes, String dimensionUnit, BigDecimal length, BigDecimal width,
                                BigDecimal height, BigDecimal depth, BigDecimal diameter, String specialDimensions,
                                String dimensionsText, String pricingMode, BigDecimal fixedPrice, BigDecimal baseCost,
                                String markupStrategy, BigDecimal markupPercent, BigDecimal packagingCost, String packagingMode,
                                BigDecimal freightCost, String freightMode, BigDecimal specialCost, String specialCostNotes,
                                List<ImageDto> images, List<SizeDto> sizes, List<ComponentDto> components,
                                List<ProductAttributeDto> attributes, List<ConsumptionDto> consumptions,
                                List<ConstraintDto> constraints, List<SupplierLinkDto> suppliers, List<String> setupWarnings,
                                boolean costsVisible, Instant createdAt, Instant updatedAt, String createdByName,
                                String updatedByName, Long version) {}

    public record ProductRequest(
            @NotBlank(message = "Escribe el nombre comercial.") @Size(max = 150) String name,
            @Size(max = 40) String baseCode,
            @NotNull(message = "Selecciona la categoría.") Long categoryId,
            @Size(max = 2000) String description,
            @Size(max = 2000) String commercialDescription,
            @Min(0) @Max(730) Integer manufacturingDays,
            @Size(max = 2000) String internalNotes,
            @Pattern(regexp = "cm|mm|m|in", message = "Unidad no válida.") String dimensionUnit,
            @DecimalMin("0") BigDecimal length, @DecimalMin("0") BigDecimal width, @DecimalMin("0") BigDecimal height,
            @DecimalMin("0") BigDecimal depth, @DecimalMin("0") BigDecimal diameter,
            @Size(max = 500) String specialDimensions,
            @Pattern(regexp = "COST_PLUS|FIXED_PRICE", message = "Modo de precio no válido.") String pricingMode,
            @DecimalMin(value = "0", message = "El costo no puede ser negativo.") BigDecimal baseCost,
            @DecimalMin(value = "0", message = "El precio no puede ser negativo.") BigDecimal fixedPrice,
            @Pattern(regexp = "MARKUP_ON_COST|MARGIN_ON_SALE", message = "Estrategia no válida.") String markupStrategy,
            @DecimalMin("0") @DecimalMax("1000") BigDecimal markupPercent,
            @DecimalMin("0") BigDecimal packagingCost,
            @Pattern(regexp = "IN_COST|SEPARATE_CHARGE|ABSORBED") String packagingMode,
            @DecimalMin("0") BigDecimal freightCost,
            @Pattern(regexp = "IN_COST|SEPARATE_CHARGE|ABSORBED") String freightMode,
            @DecimalMin("0") BigDecimal specialCost,
            @Size(max = 500) String specialCostNotes,
            Long version) {}

    public record SizeItem(Long id, @NotBlank(message = "Escribe el código del tamaño.") @Size(max = 10) String code,
                           @NotBlank(message = "Escribe el nombre del tamaño.") @Size(max = 80) String name,
                           @DecimalMin("0") BigDecimal baseCost, @DecimalMin("0") BigDecimal fixedPrice,
                           @DecimalMin("0") BigDecimal length, @DecimalMin("0") BigDecimal width, @DecimalMin("0") BigDecimal height,
                           @DecimalMin("0") BigDecimal depth, @DecimalMin("0") BigDecimal diameter, Boolean active) {}

    public record SizesRequest(@NotNull @Valid List<SizeItem> sizes) {}

    public record ComponentItem(@NotNull @Pattern(regexp = "WOOD|UPHOLSTERY|LABOR|HARDWARE|STONE|FINISH|OTHER") String componentType,
                                @NotBlank @Size(max = 120) String name,
                                @NotNull @DecimalMin("0") BigDecimal cost) {}

    public record ComponentsRequest(@NotNull @Valid List<ComponentItem> components) {}

    public record AllowedOptionItem(@NotNull Long optionId, Boolean active) {}

    public record AttributeItem(@NotNull Long attributeId, Boolean required, Long defaultOptionId,
                                @NotEmpty(message = "Selecciona al menos una opción permitida.") @Valid List<AllowedOptionItem> options) {}

    public record AttributesRequest(@NotNull @Valid List<AttributeItem> attributes) {}

    public record ConsumptionItem(Long sizeId, @NotNull Long attributeId,
                                  @NotNull @DecimalMin(value = "0.0001", message = "La cantidad debe ser mayor a cero.") BigDecimal quantity,
                                  @NotBlank String unitCode, Boolean includedInBase, Long standardOptionId, @Size(max = 300) String notes) {}

    public record ConsumptionsRequest(@NotNull @Valid List<ConsumptionItem> consumptions) {}

    public record ConstraintItem(@NotNull Long optionAId, Long optionBId, Long sizeId,
                                 @NotBlank(message = "Explica el motivo.") @Size(max = 300) String reason) {}

    public record ConstraintsRequest(@NotNull @Valid List<ConstraintItem> constraints) {}

    public record SupplierItem(@NotNull Long supplierId, @DecimalMin("0") BigDecimal cost, @Min(0) Integer leadTimeDays,
                               @Size(max = 300) String notes) {}

    public record SuppliersRequest(@NotNull @Valid List<SupplierItem> suppliers) {}

    public record ImageRequest(@NotNull Long fileId, Boolean main, @Size(max = 200) String caption) {}

    public record ImageUpdateRequest(Boolean main, Integer sortOrder, @Size(max = 200) String caption) {}

    public record DuplicateRequest(@Size(max = 150) String name, @Size(max = 40) String baseCode) {}

    public record StatusRequest(@NotNull Boolean active) {}

    /** Datos para el configurador: sólo opciones activas y permitidas. */
    public record ConfiguratorData(Long productId, String baseCode, String name, String categoryName, String description,
                                   String commercialDescription, String dimensionsText, List<ImageDto> images,
                                   List<SizeDto> sizes, List<ProductAttributeDto> attributes, List<ConstraintDto> constraints,
                                   boolean active) {}

    public record VariantDto(Long id, String configCode, Long sizeId, String sizeName, List<String> options, Instant createdAt) {}

    public record LookupSelection(Long attributeId, Long optionId) {}

    public record LookupResult(Long productId, String baseCode, String name, Long sizeId, List<LookupSelection> selections,
                               boolean exact, String matchedCode) {}
}
