package com.barbaro.api.orders;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "orders")
@Getter
@Setter
public class Order extends TimestampedEntity {
    public enum Status { PENDING_CONFIRMATION, CONFIRMED, IN_PRODUCTION, READY_FOR_DELIVERY, DELIVERED, CANCELLED }
    public enum FinancialStatus { NO_PAYMENTS, PARTIAL_ADVANCE, ADVANCE_COVERED, PARTIAL_PAYMENT, PAID, CREDIT_BALANCE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String folio;
    @Column(name = "quotation_id", nullable = false)
    private Long quotationId;
    @Column(name = "customer_id", nullable = false)
    private Long customerId;
    @Column(name = "customer_name", nullable = false)
    private String customerName;
    @Column(name = "customer_phone")
    private String customerPhone;
    @Column(name = "customer_email")
    private String customerEmail;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING_CONFIRMATION;
    @Enumerated(EnumType.STRING)
    @Column(name = "financial_status", nullable = false)
    private FinancialStatus financialStatus = FinancialStatus.NO_PAYMENTS;
    @Column(name = "estimated_delivery")
    private LocalDate estimatedDelivery;
    @Column(name = "delivery_address")
    private String deliveryAddress;
    private String notes;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency = "MXN";
    @Column(nullable = false)
    private BigDecimal subtotal;
    @Column(name = "tax_amount", nullable = false)
    private BigDecimal taxAmount;
    @Column(nullable = false)
    private BigDecimal total;
    @Column(name = "advance_required", nullable = false)
    private BigDecimal advanceRequired;
    @Column(name = "total_paid", nullable = false)
    private BigDecimal totalPaid = BigDecimal.ZERO;
    @Column(nullable = false)
    private BigDecimal balance;
    @Column(name = "estimated_cost", nullable = false)
    private BigDecimal estimatedCost = BigDecimal.ZERO;
    @Column(name = "confirmed_at")
    private Instant confirmedAt;
    @Column(name = "delivered_at")
    private Instant deliveredAt;
    @Column(name = "cancelled_at")
    private Instant cancelledAt;
    @Column(name = "cancel_reason")
    private String cancelReason;
    @Column(name = "products_subtotal", nullable = false)
    private BigDecimal productsSubtotal = BigDecimal.ZERO;
    @Column(name = "discount_amount", nullable = false)
    private BigDecimal discountAmount = BigDecimal.ZERO;
    @Column(name = "freight_amount", nullable = false)
    private BigDecimal freightAmount = BigDecimal.ZERO;
    @Column(name = "packaging_amount", nullable = false)
    private BigDecimal packagingAmount = BigDecimal.ZERO;
    @Column(name = "tax_base", nullable = false)
    private BigDecimal taxBase = BigDecimal.ZERO;
    @Column(name = "apply_tax", nullable = false)
    private boolean applyTax = true;
    @Column(name = "tax_rate", nullable = false)
    private BigDecimal taxRate = BigDecimal.ZERO;
    @Column(name = "advance_percent", nullable = false)
    private BigDecimal advancePercent = BigDecimal.ZERO;
    @Column(name = "terms_snapshot")
    private String termsSnapshot;
    @Column(name = "quotation_notes")
    private String quotationNotes;
    @Column(name = "pdf_options")
    private String pdfOptions;
    @Column(name = "created_by")
    private Long createdBy;
}
