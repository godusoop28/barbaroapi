package com.barbaro.api.quotations;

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

    public record ItemOptionDto(Long attributeId, Long optionId, String attributeName, String optionName, String optionCode) {}

    public record ItemDto(Long id, int sortOrder, Long productId, String productName, String categoryName, String baseCode,
                          String configCode, Long imageFileId, String imageUrl, String description, String dimensionsText,
                          Long sizeId, String sizeName, List<ItemOptionDto> options, int quantity, BigDecimal unitPrice,
                          String discountType, BigDecimal discountValue, BigDecimal discountAmount, BigDecimal grossAmount,
                          BigDecimal netAmount, BigDecimal separateFreight, BigDecimal separatePackaging,
                          BigDecimal unitCost, BigDecimal totalCost, List<PricingModel.Step> pricingSteps) {}

    public record CustomerRef(Long id, String name, String phone, String email) {}

    public record RevisionRef(Long id, String folio, int revisionNumber, String status) {}

    public record QuotationDetail(Long id, String folio, Long rootId, Long revisionOfId, int revisionNumber, CustomerRef customer,
                                  String status, LocalDate quoteDate, LocalDate validUntil, Long responsibleId,
                                  String responsibleName, String deliveryAddress, String notes,
                                  List<SettingsService.TermSnapshot> terms, String currency, BigDecimal taxRate,
                                  BigDecimal advancePercent, String generalDiscountType, BigDecimal generalDiscountValue,
                                  BigDecimal freightAmount, BigDecimal packagingAmount, BigDecimal productsSubtotal,
                                  BigDecimal lineDiscountsTotal, BigDecimal generalDiscountAmount, BigDecimal taxBase,
                                  BigDecimal taxAmount, BigDecimal total, BigDecimal advanceRequired,
                                  BigDecimal balanceAfterAdvance, BigDecimal totalCost, BigDecimal estimatedProfit,
                                  BigDecimal suggestedFreight, BigDecimal suggestedPackaging, List<ItemDto> items,
                                  Long orderId, String orderFolio, List<RevisionRef> revisions, List<String> allowedActions,
                                  Instant issuedAt, Instant sentAt, Instant acceptedAt, Instant rejectedAt, Instant cancelledAt,
                                  String statusReason, Instant createdAt, Instant updatedAt, Long version) {}

    public record ItemRequest(Long id,
                              @NotNull(message = "Selecciona el producto.") Long productId,
                              Long sizeId,
                              @Valid List<PricingDtos.SelectionRequest> selections,
                              @NotNull @Min(value = 1, message = "La cantidad debe ser al menos 1.") @Max(10000) Integer quantity,
                              @Pattern(regexp = "PERCENT|AMOUNT") String discountType,
                              @DecimalMin(value = "0", message = "El descuento no puede ser negativo.") BigDecimal discountValue,
                              @Size(max = 2000) String description) {}

    public record QuotationRequest(@NotNull(message = "Selecciona el cliente.") Long customerId,
                                   LocalDate validUntil,
                                   @Size(max = 400) String deliveryAddress,
                                   @Size(max = 2000) String notes,
                                   @DecimalMin("0") @DecimalMax("99.9999") BigDecimal taxRate,
                                   @DecimalMin("0") @DecimalMax("100") BigDecimal advancePercent,
                                   @Pattern(regexp = "PERCENT|AMOUNT") String generalDiscountType,
                                   @DecimalMin(value = "0", message = "El descuento no puede ser negativo.") BigDecimal generalDiscountValue,
                                   @DecimalMin(value = "0", message = "El flete no puede ser negativo.") BigDecimal freightAmount,
                                   @DecimalMin(value = "0", message = "El embalaje no puede ser negativo.") BigDecimal packagingAmount,
                                   @Valid List<ItemRequest> items,
                                   Long version) {}

    public record StatusRequest(@NotNull @Pattern(regexp = "SENT|ACCEPTED|REJECTED|EXPIRED|CANCELLED") String status,
                                @Size(max = 500) String reason) {}

    public record PriceChange(Long itemId, String configCode, BigDecimal previousUnitPrice, BigDecimal newUnitPrice, String message) {}

    public record RefreshResult(List<PriceChange> changes, QuotationDetail quotation) {}

    public record ConvertResult(Long orderId, String orderFolio) {}
}
