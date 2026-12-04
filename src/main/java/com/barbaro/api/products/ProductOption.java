package com.barbaro.api.products;

import com.barbaro.api.pricing.PricingModel;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Opción personalizable al cotizar (tela, madera u otro material). La configuración se hace por producto:
 * consumo, tipos de material permitidos, materiales compatibles (con su importe particular en este mueble cuando
 * se costea por mueble) y material predeterminado.
 */
@Entity
@Table(name = "product_options")
@Getter
@Setter
public class ProductOption {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PricingModel.OptionKind kind;
    @Column(nullable = false)
    private String label;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PricingModel.OptionPricing pricing;
    /** Consumo por mueble (CONSUMPTION). */
    private BigDecimal quantity;
    @Column(name = "unit_code")
    private String unitCode;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PricingModel.Scaling scaling = PricingModel.Scaling.LINEAR;
    @Column(name = "default_material_id")
    private Long defaultMaterialId;
    @Column(nullable = false)
    private boolean required = true;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "product_option_types", joinColumns = @JoinColumn(name = "option_id"))
    @Column(name = "material_type_id")
    private Set<Long> typeIds = new HashSet<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "product_option_materials", joinColumns = @JoinColumn(name = "option_id"))
    @OrderBy("sortOrder ASC")
    private List<OptionMaterial> materials = new ArrayList<>();

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    /** Material compatible de la opción. productCost: importe en este mueble (PER_PRODUCT); null = pendiente. */
    @Embeddable
    @Getter
    @Setter
    public static class OptionMaterial {
        @Column(name = "material_id", nullable = false)
        private Long materialId;
        @Column(name = "product_cost")
        private BigDecimal productCost;
        @Column(name = "sort_order", nullable = false)
        private int sortOrder;

        public OptionMaterial() {}

        public OptionMaterial(Long materialId, BigDecimal productCost, int sortOrder) {
            this.materialId = materialId;
            this.productCost = productCost;
            this.sortOrder = sortOrder;
        }
    }

    public OptionMaterial material(Long materialId) {
        return materials.stream().filter(m -> m.getMaterialId().equals(materialId)).findFirst().orElse(null);
    }
}
