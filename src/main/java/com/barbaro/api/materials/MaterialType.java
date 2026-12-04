package com.barbaro.api.materials;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "material_types")
@Getter
@Setter
public class MaterialType extends TimestampedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String code;
    @Column(name = "default_unit")
    private String defaultUnit;
    private String description;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(nullable = false)
    private boolean active = true;
    /** PER_PRODUCT: el costo lo da el carpintero por mueble (madera, carpintería). */
    @Enumerated(EnumType.STRING)
    @Column(name = "cost_basis", nullable = false)
    private com.barbaro.api.pricing.PricingModel.CostBasis costBasis = com.barbaro.api.pricing.PricingModel.CostBasis.PER_UNIT;
    /** Tarifa general por unidad (sólo si bulkPricing): se aplica a todos sus materiales con confirmación. */
    @Column(name = "standard_price")
    private java.math.BigDecimal standardPrice;
    @Column(name = "bulk_pricing", nullable = false)
    private boolean bulkPricing;
}
