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
    /** Sólo para PER_UNIT. En PER_PRODUCT queda vacía: el carpintero da un precio por mueble. */
    private BigDecimal quantity;
    @Enumerated(EnumType.STRING)
    @Column(name = "cost_basis", nullable = false)
    private PricingModel.CostBasis costBasis = PricingModel.CostBasis.PER_UNIT;
    /** Precio del carpintero por este mueble (PER_PRODUCT). null = pendiente. */
    @Column(name = "product_cost")
    private BigDecimal productCost;
    /** Participación económica: AUTOMATIC, MANUAL (importe en productCost), INCLUDED o INFORMATIVE. */
    @Enumerated(EnumType.STRING)
    @Column(name = "cost_mode", nullable = false)
    private PricingModel.MaterialCostMode costMode = PricingModel.MaterialCostMode.AUTOMATIC;
    /** Concepto de presupuesto que ya incluye este material (costMode = INCLUDED). */
    @Column(name = "included_in_cost_item_id")
    private Long includedInCostItemId;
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

    /** Mantiene cost_basis (histórico) en línea con la participación económica. */
    public void applyMode(PricingModel.MaterialCostMode mode) {
        this.costMode = mode;
        this.costBasis = mode == PricingModel.MaterialCostMode.MANUAL ? PricingModel.CostBasis.PER_PRODUCT : PricingModel.CostBasis.PER_UNIT;
    }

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
