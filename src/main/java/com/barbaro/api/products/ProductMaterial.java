package com.barbaro.api.products;

import com.barbaro.api.pricing.PricingModel;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/** Material seleccionado en el checklist del producto y la cantidad que utiliza. */
@Entity
@Table(name = "product_materials")
@Getter
@Setter
public class ProductMaterial {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "material_id", nullable = false)
    private Long materialId;
    @Column(nullable = false)
    private BigDecimal quantity;
    @Column(name = "unit_code", nullable = false)
    private String unitCode;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PricingModel.Scaling scaling = PricingModel.Scaling.LINEAR;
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
}
