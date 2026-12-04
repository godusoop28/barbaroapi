package com.barbaro.api.quotations;

import com.barbaro.api.documents.PdfOptions;
import com.barbaro.api.pricing.PricingDtos;
import com.barbaro.api.pricing.PricingModel;
import com.barbaro.api.settings.SettingsService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class QuotationDtos {
    private QuotationDtos() {}

    public record QuotationListItem(Long id, String folio, int revisionNumber, Long customerId, String customerName,
                                    String status, LocalDate quoteDate, LocalDate validUntil, String responsibleName,
                                    BigDecimal total, int itemsCount, Long orderId, String orderFolio, Instant createdAt) {}

    /** Medidas personalizadas de la partida. Los campos de costo sólo se incluyen con COSTS_VIEW. */
    public record CustomLineDto(String unit, String referenceDimension, BigDecimal originalMeasure, BigDecimal requestedMeasure,
                                BigDecimal requestedLength, BigDecimal requestedWidth, BigDecimal requestedHeight,
                                BigDecimal requestedDiameter, String originalDimensionsText, String requestedDimensionsText,
                                BigDecimal factor, String method, String referenceCostSource, BigDecimal referenceCost,
                                BigDecimal adjustedCost, Instant calculatedAt) {}

    public record ItemDto(Long id, int sortOrder, Long productId, String categoryName, String baseCode, Long imageFileId,
                          String imageUrl, String description, String dimensionsText, String materialsText,
                          String manufacturingTimeText, boolean customDimensions, CustomLineDto custom, int quantity,
                          BigDecimal unitPrice, String discountType, BigDecimal discountValue, BigDecimal discountAmount,
                          BigDecimal grossAmount, BigDecimal netAmount, BigDecimal separateFreight, BigDecimal separatePackaging,
                          BigDecimal unitCost, BigDecimal totalCost, List<PricingModel.Step> pricingSteps,
                          PricingDtos.LineOverrides overrides, String priceSource, boolean costKnown,
List<OptionTextDto> options, List<ComponentDto> components, List<PricingDtos.SelectionRequest> selections,
                          BigDecimal freightAmount, BigDecimal packagingAmount, boolean manualPrice, String optionsText) {}

    /** Característica elegida de la partida (comercial: aparece en PDF y pedido). */
    public record OptionTextDto(String label, String value) {}

    /**
     * Concepto histórico de la partida. Importes (unitPrice/amount) sólo con COSTS_VIEW, salvo flete/emplaye cobrados aparte.
     * fixed = mano de obra fija (no modificable); adjusted = importe ajustado en la partida.
     */
    public record ComponentDto(String kind, String concept, Long optionId, String label, Long materialId, String materialName,
                               String materialTypeName, String supplierName, BigDecimal quantity, String unitCode, BigDecimal unitPrice,
                               BigDecimal amount, String chargeMode, boolean fixed, boolean adjusted) {}

    /** Mano de obra fija que el cliente cree vigente. Si se envía y no coincide con la del producto, se rechaza. */
    public record FixedLaborCheck(@NotNull PricingModel.LaborConcept concept, @Size(max = 120) String label, BigDecimal amount) {}


    public record CustomerRef(Long id, String name, String whatsapp, String email) {}

    public record RevisionRef(Long id, String folio, int revisionNumber, String status) {}

    public record QuotationDetail(Long id, String folio, Long rootId, Long revisionOfId, int revisionNumber, CustomerRef customer,
                                  String status, LocalDate quoteDate, LocalDate validUntil, Long responsibleId,
                                  String responsibleName, String deliveryAddress, String notes,
                                  List<SettingsService.TermSnapshot> terms, String currency, boolean applyTax, BigDecimal taxRate,
                                  BigDecimal advancePercent, String generalDiscountType, BigDecimal generalDiscountValue,
                                  BigDecimal freightAmount, BigDecimal packagingAmount, BigDecimal productsSubtotal,
                                  BigDecimal lineDiscountsTotal, BigDecimal generalDiscountAmount, BigDecimal taxBase,
                                  BigDecimal taxAmount, BigDecimal total, BigDecimal advanceRequired,
                                  BigDecimal balanceAfterAdvance, BigDecimal totalCost, BigDecimal estimatedProfit,
                                  List<ItemDto> items, Long orderId, String orderFolio, List<RevisionRef> revisions,
                                  List<String> allowedActions, PdfOptions pdfOptions, Instant issuedAt, Instant sentAt,
                                  Instant acceptedAt, Instant rejectedAt, Instant cancelledAt, String statusReason,
                                  Instant createdAt, Instant updatedAt, Long version) {}

    /** customDimensions: null = medidas originales del producto. */
    public record ItemRequest(Long id,
                              @NotNull(message = "Selecciona el producto.") Long productId,
                              @NotNull @Min(value = 1, message = "La cantidad debe ser al menos 1.") @Max(10000) Integer quantity,
                              @Pattern(regexp = "PERCENT|AMOUNT") String discountType,
                              @DecimalMin(value = "0", message = "El descuento no puede ser negativo.") BigDecimal discountValue,
                              @Valid PricingDtos.CustomDimensionsRequest customDimensions,
                              @Size(max = 2000) String description,
                              @Valid PricingDtos.LineOverrides overrides,
                              @Valid @Size(max = 50) List<PricingDtos.SelectionRequest> selections,
                              @DecimalMin(value = "0", message = "El flete no puede ser negativo.") BigDecimal freightAmount,
                              @DecimalMin(value = "0", message = "El emplaye no puede ser negativo.") BigDecimal packagingAmount,
                              @DecimalMin(value = "0.01", message = "El precio manual debe ser mayor a cero.")
                              @Digits(integer = 12, fraction = 2, message = "Usa máximo dos decimales.") BigDecimal manualUnitPrice,
                              @Valid @Size(max = 20) List<FixedLaborCheck> fixedLabor) {
        public ItemRequest(Long id, Long productId, Integer quantity, String discountType, BigDecimal discountValue,
                           PricingDtos.CustomDimensionsRequest customDimensions, String description) {
            this(id, productId, quantity, discountType, discountValue, customDimensions, description, null, null, null, null, null, null);
        }
        public ItemRequest(Long id, Long productId, Integer quantity, String discountType, BigDecimal discountValue,
                           PricingDtos.CustomDimensionsRequest customDimensions, String description, PricingDtos.LineOverrides overrides) {
            this(id, productId, quantity, discountType, discountValue, customDimensions, description, overrides, null, null, null, null, null);
        }
        public ItemRequest(Long id, Long productId, Integer quantity, String discountType, BigDecimal discountValue,
                           PricingDtos.CustomDimensionsRequest customDimensions, String description,
                           List<PricingDtos.SelectionRequest> selections, BigDecimal freightAmount, BigDecimal packagingAmount,
                           BigDecimal manualUnitPrice, List<FixedLaborCheck> fixedLabor) {
            this(id, productId, quantity, discountType, discountValue, customDimensions, description, null, selections, freightAmount,
                    packagingAmount, manualUnitPrice, fixedLabor);
        }
    }

    /** Sin flete/embalaje manuales (se toman de los productos) y con IVA por interruptor. */
    public record QuotationRequest(@NotNull(message = "Selecciona el cliente.") Long customerId,
                                   LocalDate validUntil,
                                   @Size(max = 400) String deliveryAddress,
                                   @Size(max = 2000) String notes,
                                   Boolean applyTax,
                                   @DecimalMin("0") @DecimalMax("100") BigDecimal advancePercent,
                                   @Pattern(regexp = "PERCENT|AMOUNT") String generalDiscountType,
                                   @DecimalMin(value = "0", message = "El descuento no puede ser negativo.") BigDecimal generalDiscountValue,
                                   @Valid List<ItemRequest> items,
                                   Long version) {}

    public record StatusRequest(@NotNull @Pattern(regexp = "SENT|ACCEPTED|REJECTED|EXPIRED|CANCELLED") String status,
                                @Size(max = 500) String reason) {}

    public record PriceChange(Long itemId, String baseCode, BigDecimal previousUnitPrice, BigDecimal newUnitPrice, String message) {}

    public record RefreshResult(List<PriceChange> changes, QuotationDetail quotation) {}

    /** alreadyConverted = true cuando la cotización ya tenía pedido (operación idempotente). */
    public record ConvertResult(Long orderId, String orderFolio, boolean alreadyConverted) {}
}
