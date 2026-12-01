package com.barbaro.api.payments;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Movimiento de cobro a cliente. Nunca se elimina: se anula con motivo. */
@Entity
@Table(name = "customer_payments")
@Getter
@Setter
public class CustomerPayment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String folio;
    @Column(name = "order_id", nullable = false)
    private Long orderId;
    @Column(name = "customer_id", nullable = false)
    private Long customerId;
    @Column(name = "payment_date", nullable = false)
    private LocalDate paymentDate;
    @Column(nullable = false)
    private BigDecimal amount;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency = "MXN";
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentEnums.Method method;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentEnums.Kind kind;
    private String reference;
    @Column(name = "attachment_id")
    private Long attachmentId;
    private String notes;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentEnums.Status status = PaymentEnums.Status.VALID;
    @Column(name = "void_reason")
    private String voidReason;
    @Column(name = "voided_by")
    private Long voidedBy;
    @Column(name = "voided_at")
    private Instant voidedAt;
    @Column(name = "idempotency_key")
    private String idempotencyKey;
    @Column(name = "created_by", nullable = false)
    private Long createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Version
    private Long version;
}
