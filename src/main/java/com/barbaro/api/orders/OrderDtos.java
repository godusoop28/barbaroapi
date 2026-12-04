package com.barbaro.api.orders;

import com.barbaro.api.documents.PdfOptions;
import com.barbaro.api.quotations.QuotationDtos;
import com.barbaro.api.settings.SettingsService;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

public final class OrderDtos {
    private OrderDtos() {}

    /** totalPaid / balance / advancePending sólo con CUSTOMER_PAYMENTS_VIEW. */
    public record OrderListItem(Long id, String folio, Long quotationId, String quotationFolio, Long customerId, String customerName,
                                String status, String financialStatus, BigDecimal total, BigDecimal advanceRequired,
                                BigDecimal totalPaid, BigDecimal balance, BigDecimal advancePending, LocalDate estimatedDelivery,
                                Instant createdAt) {}

    public record OrderItemDto(Long id, Long productId, String categoryName, String baseCode, String description,
                               String optionsText, String dimensionsText, String materialsText, String manufacturingTimeText,
                               String imageUrl, boolean customDimensions, QuotationDtos.CustomLineDto custom, int quantity,
                               BigDecimal unitPrice, BigDecimal grossAmount, BigDecimal discountAmount, BigDecimal netAmount,
                               BigDecimal unitCost, List<QuotationDtos.ComponentDto> components) {}

    public record AssignmentDto(Long id, Long supplierId, String supplierName, String description, BigDecimal agreedCost,
                                BigDecimal advanceRequired, BigDecimal totalPaid, BigDecimal balance, BigDecimal advancePending,
                                LocalDate estimatedDelivery, String conditions, String status, Set<Long> itemIds, Long version) {}

    public record HistoryEntry(Instant at, String userEmail, String action, String description) {}

    public record OrderDetail(Long id, String folio, Long quotationId, String quotationFolio, Long customerId, String customerName,
                              String customerWhatsapp, String customerEmail, String status, String financialStatus,
                              LocalDate estimatedDelivery, String deliveryAddress, String notes, String quotationNotes, String currency,
                              BigDecimal productsSubtotal, BigDecimal discountAmount, BigDecimal freightAmount,
                              BigDecimal packagingAmount, BigDecimal subtotal, boolean applyTax, BigDecimal taxRate,
                              BigDecimal taxAmount, BigDecimal total, BigDecimal advancePercent, BigDecimal advanceRequired,
                              BigDecimal totalPaid, BigDecimal balance, BigDecimal advancePending, BigDecimal estimatedCost,
                              BigDecimal suppliersAgreedTotal, BigDecimal suppliersPaidTotal, BigDecimal suppliersBalance,
                              BigDecimal estimatedProfit, List<OrderItemDto> items, List<AssignmentDto> suppliers,
                              List<SettingsService.TermSnapshot> terms, PdfOptions pdfOptions,
                              List<String> allowedStatuses, List<HistoryEntry> history, Instant confirmedAt,
                              Instant deliveredAt, Instant cancelledAt, String cancelReason, Instant createdAt, Long version) {}

    public record OrderUpdateRequest(LocalDate estimatedDelivery, @Size(max = 400) String deliveryAddress,
                                     @Size(max = 2000) String notes, Long version) {}

    public record OrderStatusRequest(@NotNull @Pattern(regexp = "CONFIRMED|IN_PRODUCTION|READY_FOR_DELIVERY|DELIVERED|CANCELLED") String status,
                                     @Size(max = 500) String reason) {}

    public record AssignmentRequest(@NotNull(message = "Selecciona el proveedor.") Long supplierId,
                                    @NotBlank(message = "Describe los trabajos o materiales.") @Size(max = 1000) String description,
                                    @NotNull(message = "Indica el costo acordado.") @DecimalMin(value = "0.01", message = "El costo acordado debe ser mayor a cero.") BigDecimal agreedCost,
                                    @DecimalMin(value = "0", message = "El anticipo no puede ser negativo.") BigDecimal advanceRequired,
                                    LocalDate estimatedDelivery,
                                    @Size(max = 1000) String conditions,
                                    @Pattern(regexp = "PENDING|IN_PROGRESS|DELIVERED|CANCELLED") String status,
                                    Set<Long> itemIds,
                                    Long version) {}
}
