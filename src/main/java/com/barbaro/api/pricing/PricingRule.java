package com.barbaro.api.pricing;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Regla de precio asociada directamente a un material (global o limitada a un producto).
 * Las reglas históricas sobre opciones, rangos o tamaños se conservan desactivadas.
 */
@Entity
@Table(name = "pricing_rules")
@Getter
@Setter
public class PricingRule extends TimestampedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String name;
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false)
    private PricingModel.TargetType targetType = PricingModel.TargetType.MATERIAL;
    @Column(name = "option_id")
    private Long optionId;
    @Column(name = "material_id")
    private Long materialId;
    @Column(name = "grade_id")
    private Long gradeId;
    @Column(name = "product_id")
    private Long productId;
    @Column(name = "size_id")
    private Long sizeId;
    @Enumerated(EnumType.STRING)
    @Column(name = "rule_type", nullable = false)
    private PricingModel.RuleType ruleType;
    @Enumerated(EnumType.STRING)
    @Column(name = "base_type", nullable = false)
    private PricingModel.BaseType baseType;
    @Enumerated(EnumType.STRING)
    @Column(name = "component_type")
    private PricingModel.ComponentType componentType;
    @Column(nullable = false)
    private BigDecimal value = BigDecimal.ZERO;
    @Column(name = "reference_price")
    private BigDecimal referencePrice;
    @Column(name = "unit_code")
    private String unitCode;
    @Column(nullable = false)
    private int priority = 100;
    @Column(nullable = false)
    private boolean stackable;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "updated_by")
    private Long updatedBy;

    public PricingModel.RuleData toData() {
        return new PricingModel.RuleData(id, name, ruleType, baseType, value, referencePrice, unitCode, productId != null);
    }
}
