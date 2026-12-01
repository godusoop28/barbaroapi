package com.barbaro.api.orders;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/** Asignación de un proveedor a un pedido, con su costo acordado y saldo propio. */
@Entity
@Table(name = "order_suppliers")
@Getter
@Setter
public class OrderSupplier extends TimestampedEntity {
    public enum Status { PENDING, IN_PROGRESS, DELIVERED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "order_id", nullable = false)
    private Long orderId;
    @Column(name = "supplier_id", nullable = false)
    private Long supplierId;
    @Column(nullable = false)
    private String description;
    @Column(name = "agreed_cost", nullable = false)
    private BigDecimal agreedCost;
    @Column(name = "advance_required", nullable = false)
    private BigDecimal advanceRequired = BigDecimal.ZERO;
    @Column(name = "total_paid", nullable = false)
    private BigDecimal totalPaid = BigDecimal.ZERO;
    @Column(nullable = false)
    private BigDecimal balance;
    @Column(name = "estimated_delivery")
    private LocalDate estimatedDelivery;
    private String conditions;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING;
    @Column(name = "created_by")
    private Long createdBy;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "order_supplier_items", joinColumns = @JoinColumn(name = "order_supplier_id"))
    @Column(name = "order_item_id")
    private Set<Long> itemIds = new HashSet<>();
}
