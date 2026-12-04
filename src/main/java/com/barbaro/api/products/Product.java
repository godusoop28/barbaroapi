package com.barbaro.api.products;

import com.barbaro.api.common.TimestampedEntity;
import com.barbaro.api.pricing.PricingModel;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Producto del catálogo identificado por su código (ej. SOF-001-3P). Su costo de fabricación se calcula
 * con la composición de materiales (product_materials). Columnas históricas conservadas sin uso activo:
 * name, description, commercial_description, depth, manufacturing_days, pricing_mode, base_cost,
 * fixed_price, special_cost (se exponen como referencia histórica cuando corresponde).
 */
@Entity
@Table(name = "products")
@Getter
@Setter
public class Product extends TimestampedEntity {
    public enum ChargeMode { IN_COST, SEPARATE_CHARGE, ABSORBED }
    public enum TimeUnit { DAYS, WEEKS, MONTHS }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "base_code", nullable = false)
    private String baseCode;
    /** Histórico: nombre comercial anterior (ya no se captura). */
    private String name;
    @Column(name = "category_id", nullable = false)
    private Long categoryId;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "manufacturing_time_value")
    private Integer manufacturingTimeValue;
    @Column(name = "manufacturing_time_max")
    private Integer manufacturingTimeMax;
    @Enumerated(EnumType.STRING)
    @Column(name = "manufacturing_time_unit")
    private TimeUnit manufacturingTimeUnit;
    @Column(name = "internal_notes")
    private String internalNotes;
    @Column(name = "dimension_unit", nullable = false)
    private String dimensionUnit = "cm";
    private BigDecimal length;
    private BigDecimal width;
    private BigDecimal height;
    private BigDecimal diameter;
    @Column(name = "special_dimensions")
    private String specialDimensions;
    /** Histórico: costo base manual anterior (referencia, no se usa en cálculos). */
    @Column(name = "base_cost", updatable = false, insertable = false)
    private BigDecimal legacyBaseCost;
    /** Histórico: precio comercial fijo anterior (referencia, no se usa en cálculos). */
    @Column(name = "fixed_price", updatable = false, insertable = false)
    private BigDecimal legacyFixedPrice;
    @Enumerated(EnumType.STRING)
    @Column(name = "pricing_mode", nullable = false)
    private PricingModel.PricingMode pricingMode = PricingModel.PricingMode.COST_PLUS;
    /** Precio comercial base (sin IVA) para BASE_PLUS_OPTIONS y FIXED_PRICE. null = pendiente. */
    @Column(name = "base_price")
    private BigDecimal basePrice;
    @Column(name = "freight_adjustable", nullable = false)
    private boolean freightAdjustable;
    @Column(name = "packaging_adjustable", nullable = false)
    private boolean packagingAdjustable;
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
    // ---- Medidas personalizadas (regla de tres)
    @Column(name = "custom_dimensions_enabled", nullable = false)
    private boolean customDimensionsEnabled;
    @Enumerated(EnumType.STRING)
    @Column(name = "reference_dimension")
    private PricingModel.Dimension referenceDimension;
    @Enumerated(EnumType.STRING)
    @Column(name = "adjustment_method", nullable = false)
    private PricingModel.AdjustmentMethod adjustmentMethod = PricingModel.AdjustmentMethod.PROPORTIONAL;
    @Enumerated(EnumType.STRING)
    @Column(name = "reference_cost_source", nullable = false)
    private PricingModel.ReferenceSource referenceCostSource = PricingModel.ReferenceSource.MATERIALS;
    @Column(name = "supplier_reference_cost")
    private BigDecimal supplierReferenceCost;
    @Column(name = "custom_min_measure")
    private BigDecimal customMinMeasure;
    @Column(name = "custom_max_measure")
    private BigDecimal customMaxMeasure;
    // ---- Método de costo de fabricación y de precio de venta (independientes)
    @Enumerated(EnumType.STRING)
    @Column(name = "cost_method", nullable = false)
    private PricingModel.CostMethod costMethod = PricingModel.CostMethod.AUTOMATIC;
    @Enumerated(EnumType.STRING)
    @Column(name = "price_method", nullable = false)
    private PricingModel.PriceMethod priceMethod = PricingModel.PriceMethod.AUTOMATIC;
    /** Precio de venta sin IVA establecido por la administradora (priceMethod = MANUAL). */
    @Column(name = "manual_price")
    private BigDecimal manualPrice;
    /** Origen del precio manual: MANUAL, SUGGESTED, CATALOG o FILE. */
    @Column(name = "manual_price_source")
    private String manualPriceSource;
    /** Flete y embalaje combinados (un solo importe, no se divide). */
    @Column(name = "logistics_cost", nullable = false)
    private BigDecimal logisticsCost = BigDecimal.ZERO;
    @Enumerated(EnumType.STRING)
    @Column(name = "logistics_mode", nullable = false)
    private ChargeMode logisticsMode = ChargeMode.IN_COST;
    /** CONFIRMED o FILE_PENDING_VALIDATION (datos tomados de un archivo, por validar). */
    @Column(name = "cost_validation")
    private String costValidation;
    /** Origen de los datos económicos (archivo, hoja, fila). */
    @Column(name = "economic_source")
    private String economicSource;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "updated_by")
    private Long updatedBy;
}
