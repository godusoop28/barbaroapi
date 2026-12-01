package com.barbaro.api.products;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Modelo base de mueble. Las combinaciones de características NO se registran como productos. */
@Entity
@Table(name = "products")
@Getter
@Setter
public class Product extends TimestampedEntity {
    public enum PricingMode { COST_PLUS, FIXED_PRICE }
    public enum ChargeMode { IN_COST, SEPARATE_CHARGE, ABSORBED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "base_code", nullable = false)
    private String baseCode;
    @Column(nullable = false)
    private String name;
    @Column(name = "category_id", nullable = false)
    private Long categoryId;
    private String description;
    @Column(name = "commercial_description")
    private String commercialDescription;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "manufacturing_days")
    private Integer manufacturingDays;
    @Column(name = "internal_notes")
    private String internalNotes;
    @Column(name = "dimension_unit", nullable = false)
    private String dimensionUnit = "cm";
    private BigDecimal length;
    private BigDecimal width;
    private BigDecimal height;
    private BigDecimal depth;
    private BigDecimal diameter;
    @Column(name = "special_dimensions")
    private String specialDimensions;
    @Enumerated(EnumType.STRING)
    @Column(name = "pricing_mode", nullable = false)
    private PricingMode pricingMode = PricingMode.COST_PLUS;
    @Column(name = "base_cost")
    private BigDecimal baseCost;
    @Column(name = "fixed_price")
    private BigDecimal fixedPrice;
    @Column(name = "markup_strategy")
    private String markupStrategy;
    @Column(name = "markup_percent")
    private BigDecimal markupPercent;
    @Column(name = "packaging_cost", nullable = false)
    private BigDecimal packagingCost = BigDecimal.ZERO;
    @Enumerated(EnumType.STRING)
    @Column(name = "packaging_mode", nullable = false)
    private ChargeMode packagingMode = ChargeMode.IN_COST;
    @Column(name = "freight_cost", nullable = false)
    private BigDecimal freightCost = BigDecimal.ZERO;
    @Enumerated(EnumType.STRING)
    @Column(name = "freight_mode", nullable = false)
    private ChargeMode freightMode = ChargeMode.IN_COST;
    @Column(name = "special_cost", nullable = false)
    private BigDecimal specialCost = BigDecimal.ZERO;
    @Column(name = "special_cost_notes")
    private String specialCostNotes;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "updated_by")
    private Long updatedBy;
}
