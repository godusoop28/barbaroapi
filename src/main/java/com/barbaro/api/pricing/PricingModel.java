package com.barbaro.api.pricing;

import java.math.BigDecimal;
import java.util.List;

/**
 * Modelo de entrada/salida del motor de precios. Es independiente de JPA para que el motor sea
 * una función pura, reutilizable y fácil de probar.
 *
 * <p>Desde la segunda iteración el costo de fabricación se obtiene de la composición de materiales del
 * producto (cantidad × precio autorizado, ajustado por la regla del material), o del costo confirmado por
 * el proveedor cuando el producto así lo indica como referencia.
 */
public final class PricingModel {
    private PricingModel() {}

    public enum ChargeMode { IN_COST, SEPARATE_CHARGE, ABSORBED }
    public enum MarkupStrategy { MARKUP_ON_COST, MARGIN_ON_SALE }
    /** OPTION y GRADE sólo existen en reglas históricas desactivadas. */
    public enum TargetType { MATERIAL, OPTION, GRADE }

    /**
     * Tipos de regla por material. Cada uno tiene una base de cálculo explícita:
     * <ul>
     *   <li>UNIT_PRICE: precio autorizado por unidad del material (sustituye su precio por unidad).</li>
     *   <li>PERCENTAGE + MATERIAL_UNIT_PRICE: incremento % sobre (cantidad × precio del material).</li>
     *   <li>PERCENTAGE + REFERENCE_PRICE: cantidad × precio de referencia × (1 + %). Ignora el precio del material.</li>
     *   <li>FIXED_AMOUNT: incremento fijo por producto sobre el importe del material.</li>
     *   <li>PER_UNIT: incremento fijo por cada unidad consumida.</li>
     *   <li>NO_CHANGE: el precio por unidad del material ya es el costo final.</li>
     * </ul>
     * PERCENT_OF_UNIT_PRICE, MATERIAL_SUBSTITUTION y REPLACE_COMPONENT son históricos (no se aplican).
     */
    public enum RuleType { UNIT_PRICE, PERCENTAGE, FIXED_AMOUNT, PER_UNIT, NO_CHANGE,
        PERCENT_OF_UNIT_PRICE, MATERIAL_SUBSTITUTION, REPLACE_COMPONENT }

    /** BASE_COST y COMPONENT son históricos. */
    public enum BaseType { MATERIAL_UNIT_PRICE, REFERENCE_PRICE, CONSUMED_QUANTITY, NONE, BASE_COST, COMPONENT }

    /** Histórico: desglose de costo base anterior. */
    public enum ComponentType { WOOD, UPHOLSTERY, LABOR, HARDWARE, STONE, FINISH, OTHER }

    public enum DiscountType { PERCENT, AMOUNT }

    /** Cómo responde la cantidad de un material a un cambio de medidas (modalidad por componentes). */
    public enum Scaling { LINEAR, AREA, FIXED }

    public enum Dimension { LENGTH, WIDTH, HEIGHT, DIAMETER }

    /**
     * Cómo se costea un material dentro de un producto.
     * PER_UNIT: cantidad × precio por unidad del material.
     * PER_PRODUCT: precio que da el carpintero por ese mueble (madera, carpintería). No se calcula por pieza
     * ni por cantidad y varía según el mueble.
     */
    public enum CostBasis { PER_UNIT, PER_PRODUCT }

    /** A: costo completo proporcional (regla de tres). B: por componentes escalables. Mutuamente excluyentes. */
    public enum AdjustmentMethod { PROPORTIONAL, BY_COMPONENTS }

    /** Costo de referencia: el calculado por materiales o el confirmado por proveedor (nunca ambos sumados). */
    public enum ReferenceSource { MATERIALS, SUPPLIER }

    public record Dims(BigDecimal length, BigDecimal width, BigDecimal height, BigDecimal diameter) {
        public BigDecimal get(Dimension d) {
            return switch (d) {
                case LENGTH -> length;
                case WIDTH -> width;
                case HEIGHT -> height;
                case DIAMETER -> diameter;
            };
        }
    }

    public record CustomConfig(boolean enabled, Dimension referenceDimension, AdjustmentMethod method, ReferenceSource source,
                               BigDecimal supplierReferenceCost, BigDecimal minMeasure, BigDecimal maxMeasure) {}

    public record ProductData(Long id, String code, MarkupStrategy markupStrategy, BigDecimal markupPercent,
                              BigDecimal packagingCost, ChargeMode packagingMode, BigDecimal freightCost, ChargeMode freightMode,
                              String dimensionUnit, Dims dimensions, CustomConfig custom) {}

    public record RuleData(Long id, String name, RuleType ruleType, BaseType baseType, BigDecimal value, BigDecimal referencePrice,
                           String unitCode, boolean productScoped) {}

    /** unitCode: unidad registrada en la composición; materialUnitCode: unidad actual del material. */
    public record MaterialLine(Long materialId, String name, String typeName, String unitCode, String materialUnitCode,
                               BigDecimal quantity, Scaling scaling, BigDecimal materialUnitPrice, boolean materialActive,
                               RuleData rule, CostBasis costBasis, BigDecimal productCost) {
        public MaterialLine(Long materialId, String name, String typeName, String unitCode, String materialUnitCode,
                            BigDecimal quantity, Scaling scaling, BigDecimal materialUnitPrice, boolean materialActive, RuleData rule) {
            this(materialId, name, typeName, unitCode, materialUnitCode, quantity, scaling, materialUnitPrice, materialActive, rule,
                    CostBasis.PER_UNIT, null);
        }
    }

    /** Medidas solicitadas por el cliente, en la unidad indicada (se convierten a la unidad del producto). */
    public record CustomRequest(String unit, BigDecimal length, BigDecimal width, BigDecimal height, BigDecimal diameter) {}

    public record PricingInput(ProductData product, List<MaterialLine> materials, CustomRequest custom,
                               MarkupStrategy globalMarkupStrategy, BigDecimal globalMarkupPercent,
                               boolean applyTax, BigDecimal taxRate, int quantity, DiscountType discountType,
                               BigDecimal discountValue) {}

    public record Issue(String code, String message, Long materialId) {}

    /** Paso del desglose. kind: COST (interno), PRICE (comercial), INFO. */
    public record Step(String kind, String label, String detail, BigDecimal amount) {}

    /** Importe de un material (interno: sólo con permiso de costos). */
    public record MaterialResult(Long materialId, String name, String typeName, String unitCode, BigDecimal originalQuantity,
                                 BigDecimal quantity, Scaling scaling, BigDecimal unitPrice, BigDecimal amount,
                                 String ruleDescription, boolean pending, CostBasis costBasis) {}

    /** Resultado del ajuste por medidas personalizadas. Medidas en la unidad del producto. */
    public record CustomResult(Dimension referenceDimension, String unit, BigDecimal originalMeasure, BigDecimal requestedMeasure,
                               BigDecimal factor, AdjustmentMethod method, ReferenceSource source, BigDecimal referenceCost,
                               BigDecimal adjustedCost, BigDecimal difference, Dims originalDimensions, Dims requestedDimensions) {}

    public record PricingResult(
            boolean valid,
            List<Issue> errors,
            List<Issue> warnings,
            List<Step> steps,
            List<MaterialResult> materials,
            BigDecimal materialsCost,
            BigDecimal manufacturingCost,
            BigDecimal packagingCost,
            ChargeMode packagingMode,
            BigDecimal freightCost,
            ChargeMode freightMode,
            BigDecimal costForPrice,
            BigDecimal totalCost,
            MarkupStrategy markupStrategy,
            BigDecimal markupPercent,
            BigDecimal unitPrice,
            int quantity,
            BigDecimal grossAmount,
            BigDecimal discountAmount,
            BigDecimal netAmount,
            boolean applyTax,
            BigDecimal taxRate,
            BigDecimal taxAmount,
            BigDecimal total,
            BigDecimal separateFreight,
            BigDecimal separatePackaging,
            BigDecimal estimatedProfit,
            BigDecimal estimatedMarginPercent,
            CustomResult custom) {}
}
