package com.barbaro.api.quotations;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "quotations")
@Getter
@Setter
public class Quotation extends TimestampedEntity {
    public enum Status { DRAFT, ISSUED, SENT, ACCEPTED, REJECTED, EXPIRED, CONVERTED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String folio;
    @Column(name = "root_id")
    private Long rootId;
    @Column(name = "revision_of_id")
    private Long revisionOfId;
    @Column(name = "revision_number", nullable = false)
    private int revisionNumber;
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
    private Status status = Status.DRAFT;
    @Column(name = "quote_date", nullable = false)
    private LocalDate quoteDate;
    @Column(name = "valid_until", nullable = false)
    private LocalDate validUntil;
    @Column(name = "responsible_id", nullable = false)
    private Long responsibleId;
    @Column(name = "responsible_name", nullable = false)
    private String responsibleName;
    @Column(name = "delivery_address")
    private String deliveryAddress;
    private String notes;
    @Column(name = "terms_snapshot")
    private String termsSnapshot;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency = "MXN";
    @Column(name = "tax_rate", nullable = false)
    private BigDecimal taxRate;
    @Column(name = "advance_percent", nullable = false)
    private BigDecimal advancePercent;
    @Column(name = "general_discount_type")
    private String generalDiscountType;
    @Column(name = "general_discount_value", nullable = false)
    private BigDecimal generalDiscountValue = BigDecimal.ZERO;
    @Column(name = "freight_amount", nullable = false)
    private BigDecimal freightAmount = BigDecimal.ZERO;
    @Column(name = "packaging_amount", nullable = false)
    private BigDecimal packagingAmount = BigDecimal.ZERO;
    @Column(name = "products_subtotal", nullable = false)
    private BigDecimal productsSubtotal = BigDecimal.ZERO;
    @Column(name = "line_discounts_total", nullable = false)
    private BigDecimal lineDiscountsTotal = BigDecimal.ZERO;
    @Column(name = "general_discount_amount", nullable = false)
    private BigDecimal generalDiscountAmount = BigDecimal.ZERO;
    @Column(name = "tax_base", nullable = false)
    private BigDecimal taxBase = BigDecimal.ZERO;
    @Column(name = "tax_amount", nullable = false)
    private BigDecimal taxAmount = BigDecimal.ZERO;
    @Column(nullable = false)
    private BigDecimal total = BigDecimal.ZERO;
    @Column(name = "advance_required", nullable = false)
    private BigDecimal advanceRequired = BigDecimal.ZERO;
    @Column(name = "balance_after_advance", nullable = false)
    private BigDecimal balanceAfterAdvance = BigDecimal.ZERO;
    @Column(name = "total_cost", nullable = false)
    private BigDecimal totalCost = BigDecimal.ZERO;
    @Column(name = "issued_at")
    private Instant issuedAt;
    @Column(name = "sent_at")
    private Instant sentAt;
    @Column(name = "accepted_at")
    private Instant acceptedAt;
    @Column(name = "rejected_at")
    private Instant rejectedAt;
    @Column(name = "cancelled_at")
    private Instant cancelledAt;
    @Column(name = "status_reason")
    private String statusReason;
    @Column(name = "apply_tax", nullable = false)
    private boolean applyTax = true;
    @Column(name = "pdf_options")
    private String pdfOptions;
    @Column(name = "created_by")
    private Long createdBy;
}
