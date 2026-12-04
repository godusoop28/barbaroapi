package com.barbaro.api.products;

import com.barbaro.api.pricing.PricingModel;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Mano de obra fija del producto (carpintería, tapicería u otro concepto). Se define en la ficha del producto
 * y no puede modificarse al cotizar. El proveedor que realiza el trabajo es información complementaria:
 * el concepto (p. ej. «Mano de obra de tapicería») es lo que se muestra.
 */
@Entity
@Table(name = "product_labor")
@Getter
@Setter
public class ProductLabor {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PricingModel.LaborConcept concept;
    @Column(nullable = false)
    private String label;
    /** null = pendiente de configurar. */
    private BigDecimal amount;
    @Column(name = "supplier_id")
    private Long supplierId;
    private String notes;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public static String defaultLabel(PricingModel.LaborConcept c) {
        return switch (c) {
            case CARPENTRY -> "Mano de obra de carpintería";
            case UPHOLSTERY -> "Mano de obra de tapicería";
            case OTHER -> "Otra mano de obra";
        };
    }
}
