package com.barbaro.api.products;

import com.barbaro.api.pricing.PricingModel;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Concepto de "Presupuestos y costos de fabricación" de un producto (p. ej. presupuesto de Miguel por $15,000).
 * Es un presupuesto de referencia: no representa una orden ni un pago al proveedor y no genera movimientos
 * financieros. amount es el importe unitario (null = pendiente, nunca cero); total = amount × quantity.
 */
@Entity
@Table(name = "product_cost_items")
@Getter
@Setter
public class ProductCostItem {
    public enum ValidationStatus { CONFIRMED, FILE_PENDING_VALIDATION }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "supplier_id")
    private Long supplierId;
    @Column(name = "material_id")
    private Long materialId;
    @Column(nullable = false)
    private String concept;
    @Enumerated(EnumType.STRING)
    @Column(name = "cost_type", nullable = false)
    private PricingModel.CostItemType costType = PricingModel.CostItemType.SUPPLIER_BUDGET;
    private BigDecimal amount;
    @Column(nullable = false)
    private BigDecimal quantity = BigDecimal.ONE;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PricingModel.ItemScaling scaling = PricingModel.ItemScaling.LINEAR;
    @Column(name = "budget_date")
    private LocalDate budgetDate;
    @Column(name = "budget_reference")
    private String budgetReference;
    @Enumerated(EnumType.STRING)
    @Column(name = "validation_status", nullable = false)
    private ValidationStatus validationStatus = ValidationStatus.CONFIRMED;
    @Column(name = "source_reference")
    private String sourceReference;
    private String notes;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "updated_by")
    private Long updatedBy;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
