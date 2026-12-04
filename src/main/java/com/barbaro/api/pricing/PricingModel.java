package com.barbaro.api.pricing;

import java.math.BigDecimal;
import java.util.List;

/**
 * Modelo de entrada/salida del motor de precios. Es independiente de JPA para que el motor sea
 * una función pura, reutilizable y fácil de probar.
 *
 * <p>Desde la tercera iteración un producto se compone de:
 * <ul>
 *   <li><b>Mano de obra fija</b> (carpintería, tapicería, otros): importes por mueble que no cambian al cotizar.</li>
 *   <li><b>Materiales fijos</b> (composición): materiales que siempre lleva el mueble.</li>
 *   <li><b>Opciones personalizables</b> (tela, madera, otros): el material elegido en cada partida sustituye al
 *       predeterminado (nunca se suman dos telas para la misma opción).</li>
 *   <li><b>Flete y emplaye</b>: incluidos en el precio, cargo independiente o absorbidos (nunca dos a la vez).</li>
 * </ul>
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

    /** Decisión 1: cómo se obtiene el costo de fabricación. */
    public enum CostMethod { AUTOMATIC, MANUAL, MIXED }

    /** Decisión 2: cómo se determina el precio de venta (independiente del costo). */
    public enum PriceMethod { AUTOMATIC, MANUAL }

    /**
     * Participación económica de un material en un producto.
     * AUTOMATIC: cantidad × precio unitario (con su regla). MANUAL: importe propio del material en este producto.
     * INCLUDED: incluido en un presupuesto (no se suma). INFORMATIVE: sólo describe el mueble (no se suma ni exige precio).
     */
    public enum MaterialCostMode { AUTOMATIC, MANUAL, INCLUDED, INFORMATIVE;
        public boolean economic() { return this == AUTOMATIC || this == MANUAL; }
    }

    /** Tipo de concepto de un presupuesto. No se inventan especialidades: por omisión, presupuesto de proveedor. */
    public enum CostItemType { SUPPLIER_BUDGET, MANUFACTURING, MATERIAL, SERVICE, OTHER }

    /** Cómo responde un concepto manual a un cambio de medidas. MANUAL: requiere capturar el nuevo importe. */
    public enum ItemScaling { LINEAR, AREA, FIXED, MANUAL }

    /** Con precio de venta manual y medidas especiales: cómo se obtiene el precio de la partida. */
    public enum CustomPriceMode { RECALCULATE, PROPORTIONAL, SPECIAL }

    /** De dónde sale el precio unitario usado. */
    public enum PriceSource { SUGGESTED, MANUAL, CUSTOM_RECALCULATED, CUSTOM_PROPORTIONAL, SPECIAL }

    /** A: costo completo proporcional (regla de tres). B: por componentes escalables. Mutuamente excluyentes. */
    public enum AdjustmentMethod { PROPORTIONAL, BY_COMPONENTS }

    /** Costo de referencia: el calculado por materiales o el confirmado por proveedor (nunca ambos sumados). */
    public enum ReferenceSource { MATERIALS, SUPPLIER }

    /**
     * Modalidad del precio comercial del producto.
     * <ul>
     *   <li>COST_PLUS: precio calculado = costo × estrategia de ganancia (incremento o margen).</li>
     *   <li>BASE_PLUS_OPTIONS: precio base establecido para la configuración predeterminada; los cambios de
     *       personalización suman o restan su diferencia de costo con la misma estrategia de ganancia.</li>
     *   <li>FIXED_PRICE: precio fijo; la personalización no modifica el precio (sólo describe la partida).</li>
     * </ul>
     */
    public enum PricingMode { COST_PLUS, BASE_PLUS_OPTIONS, FIXED_PRICE }

    /** Mano de obra fija del producto. */
    public enum LaborConcept { CARPENTRY, UPHOLSTERY, OTHER }

    /** Opción personalizable al cotizar. */
    public enum OptionKind { FABRIC, WOOD, MATERIAL }

    /** CONSUMPTION: consumo × precio vigente del material. PER_PRODUCT: importe del material en este mueble. */
    public enum OptionPricing { CONSUMPTION, PER_PRODUCT }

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

    /**
     * logisticsCost/logisticsMode: flete y embalaje combinados en un solo importe (no se dividen).
     * manualPrice: precio de venta sin IVA cuando priceMethod = MANUAL.
     */
    public record ProductData(Long id, String code, MarkupStrategy markupStrategy, BigDecimal markupPercent,
                              BigDecimal packagingCost, ChargeMode packagingMode, BigDecimal freightCost, ChargeMode freightMode,
                              BigDecimal logisticsCost, ChargeMode logisticsMode,
                              String dimensionUnit, Dims dimensions, CustomConfig custom,
                              CostMethod costMethod, PriceMethod priceMethod, BigDecimal manualPrice,
                              PricingMode pricingMode, BigDecimal basePrice) {
        public ProductData(Long id, String code, MarkupStrategy markupStrategy, BigDecimal markupPercent,
                           BigDecimal packagingCost, ChargeMode packagingMode, BigDecimal freightCost, ChargeMode freightMode,
                           BigDecimal logisticsCost, ChargeMode logisticsMode, String dimensionUnit, Dims dimensions, CustomConfig custom,
                           CostMethod costMethod, PriceMethod priceMethod, BigDecimal manualPrice) {
            this(id, code, markupStrategy, markupPercent, packagingCost, packagingMode, freightCost, freightMode, logisticsCost, logisticsMode,
                    dimensionUnit, dimensions, custom, costMethod, priceMethod, manualPrice, PricingMode.COST_PLUS, null);
        }
        public ProductData(Long id, String code, MarkupStrategy markupStrategy, BigDecimal markupPercent,
                           BigDecimal packagingCost, ChargeMode packagingMode, BigDecimal freightCost, ChargeMode freightMode,
                           String dimensionUnit, Dims dimensions, CustomConfig custom, PricingMode pricingMode, BigDecimal basePrice) {
            this(id, code, markupStrategy, markupPercent, packagingCost, packagingMode, freightCost, freightMode, BigDecimal.ZERO,
                    ChargeMode.IN_COST, dimensionUnit, dimensions, custom, CostMethod.AUTOMATIC, PriceMethod.AUTOMATIC, null, pricingMode, basePrice);
        }
        public ProductData(Long id, String code, MarkupStrategy markupStrategy, BigDecimal markupPercent,
                           BigDecimal packagingCost, ChargeMode packagingMode, BigDecimal freightCost, ChargeMode freightMode,
                           String dimensionUnit, Dims dimensions, CustomConfig custom) {
            this(id, code, markupStrategy, markupPercent, packagingCost, packagingMode, freightCost, freightMode, BigDecimal.ZERO,
                    ChargeMode.IN_COST, dimensionUnit, dimensions, custom, CostMethod.AUTOMATIC, PriceMethod.AUTOMATIC, null, PricingMode.COST_PLUS, null);
        }
    }

    public record RuleData(Long id, String name, RuleType ruleType, BaseType baseType, BigDecimal value, BigDecimal referencePrice,
                           String unitCode, boolean productScoped) {}

    /** unitCode: unidad registrada en la composición; materialUnitCode: unidad actual del material. */
    /**
     * unitCode: unidad registrada en la composición; materialUnitCode: unidad actual del material.
     * costMode decide si el material se suma (AUTOMATIC/MANUAL) o no (INCLUDED/INFORMATIVE).
     * productCost: importe del material en este producto (MANUAL). includedIn: concepto que ya lo incluye.
     * note: aclaración de la partida (p. ej. «sustituye a Tela base»).
     */
    public record MaterialLine(Long materialId, String name, String typeName, String unitCode, String materialUnitCode,
                               BigDecimal quantity, Scaling scaling, BigDecimal materialUnitPrice, boolean materialActive,
                               RuleData rule, CostBasis costBasis, BigDecimal productCost, MaterialCostMode costMode,
                               String includedIn, String note) {
        public MaterialLine(Long materialId, String name, String typeName, String unitCode, String materialUnitCode,
                            BigDecimal quantity, Scaling scaling, BigDecimal materialUnitPrice, boolean materialActive,
                            RuleData rule, CostBasis costBasis, BigDecimal productCost) {
            this(materialId, name, typeName, unitCode, materialUnitCode, quantity, scaling, materialUnitPrice, materialActive, rule,
                    costBasis, productCost, costBasis == CostBasis.PER_PRODUCT ? MaterialCostMode.MANUAL : MaterialCostMode.AUTOMATIC, null, null);
        }
        public MaterialLine(Long materialId, String name, String typeName, String unitCode, String materialUnitCode,
                            BigDecimal quantity, Scaling scaling, BigDecimal materialUnitPrice, boolean materialActive, RuleData rule) {
            this(materialId, name, typeName, unitCode, materialUnitCode, quantity, scaling, materialUnitPrice, materialActive, rule,
                    CostBasis.PER_UNIT, null);
        }
        public MaterialCostMode mode() {
            if (costMode != null) return costMode;
            return costBasis == CostBasis.PER_PRODUCT ? MaterialCostMode.MANUAL : MaterialCostMode.AUTOMATIC;
        }
    }

    /**
     * Concepto de "Presupuestos y costos de fabricación". amount: importe unitario (null = pendiente, nunca cero);
     * total = amount × quantity. overrideAmount: importe capturado sólo para la partida de cotización (sustituye
     * al del producto y no se vuelve a escalar).
     */
    public record CostItemLine(Long id, String concept, CostItemType type, Long supplierId, String supplierName, BigDecimal amount,
                               BigDecimal quantity, ItemScaling scaling, BigDecimal overrideAmount) {
        public CostItemLine(Long id, String concept, CostItemType type, Long supplierId, String supplierName, BigDecimal amount,
                            BigDecimal quantity, ItemScaling scaling) {
            this(id, concept, type, supplierId, supplierName, amount, quantity, scaling, null);
        }
    }

    /** Mano de obra fija. amount null = pendiente de configurar. */
    public record LaborLine(LaborConcept concept, String label, BigDecimal amount, Long supplierId, String supplierName) {}

    /**
     * Opción personalizable con el material elegido. line: material seleccionado con el consumo de la opción
     * (CONSUMPTION) o con su importe por mueble (PER_PRODUCT). line null = sin selección.
     */
    public record OptionChoice(Long optionId, OptionKind kind, String label, OptionPricing pricing, boolean required, MaterialLine line) {}

    /** Medidas solicitadas por el cliente, en la unidad indicada (se convierten a la unidad del producto). */
    public record CustomRequest(String unit, BigDecimal length, BigDecimal width, BigDecimal height, BigDecimal diameter) {}

    /**
     * customPriceMode/specialUnitPrice: decisión de precio de la partida (precio manual con medidas especiales, o
     * precio especial autorizado). La sustitución de telas y los consumos ajustados ya vienen aplicados en materials.
     * labor/options: mano de obra fija y opciones personalizables elegidas. defaultOptions: opciones con su material
     * predeterminado (para el precio base); null = las mismas que options.
     * freightOverride/packagingOverride: importe ajustado en la partida (null = el del producto).
     */
    public record PricingInput(ProductData product, List<MaterialLine> materials, List<CostItemLine> costItems, CustomRequest custom,
                               MarkupStrategy globalMarkupStrategy, BigDecimal globalMarkupPercent,
                               boolean applyTax, BigDecimal taxRate, int quantity, DiscountType discountType,
                               BigDecimal discountValue, CustomPriceMode customPriceMode, BigDecimal specialUnitPrice,
                               List<LaborLine> labor, List<OptionChoice> options, List<OptionChoice> defaultOptions,
                               BigDecimal freightOverride, BigDecimal packagingOverride) {
        public PricingInput(ProductData product, List<MaterialLine> materials, List<CostItemLine> costItems, CustomRequest custom,
                            MarkupStrategy globalMarkupStrategy, BigDecimal globalMarkupPercent,
                            boolean applyTax, BigDecimal taxRate, int quantity, DiscountType discountType,
                            BigDecimal discountValue, CustomPriceMode customPriceMode, BigDecimal specialUnitPrice) {
            this(product, materials, costItems, custom, globalMarkupStrategy, globalMarkupPercent, applyTax, taxRate, quantity, discountType,
                    discountValue, customPriceMode, specialUnitPrice, List.of(), List.of(), null, null, null);
        }
        public PricingInput(ProductData product, List<MaterialLine> materials, CustomRequest custom,
                            MarkupStrategy globalMarkupStrategy, BigDecimal globalMarkupPercent,
                            boolean applyTax, BigDecimal taxRate, int quantity, DiscountType discountType,
                            BigDecimal discountValue, List<LaborLine> labor, List<OptionChoice> options,
                            List<OptionChoice> defaultOptions, BigDecimal freightOverride, BigDecimal packagingOverride) {
            this(product, materials, List.of(), custom, globalMarkupStrategy, globalMarkupPercent, applyTax, taxRate, quantity, discountType,
                    discountValue, null, null, labor, options, defaultOptions, freightOverride, packagingOverride);
        }
        public PricingInput(ProductData product, List<MaterialLine> materials, CustomRequest custom,
                            MarkupStrategy globalMarkupStrategy, BigDecimal globalMarkupPercent,
                            boolean applyTax, BigDecimal taxRate, int quantity, DiscountType discountType, BigDecimal discountValue) {
            this(product, materials, List.of(), custom, globalMarkupStrategy, globalMarkupPercent, applyTax, taxRate, quantity,
                    discountType, discountValue, null, null);
        }
    }

    public record Issue(String code, String message, Long materialId) {}

    /** Paso del desglose. kind: COST (interno), PRICE (comercial), INFO. */
    public record Step(String kind, String label, String detail, BigDecimal amount) {}

    /** Importe de un material (interno: sólo con permiso de costos). */
    public record MaterialResult(Long materialId, String name, String typeName, String unitCode, BigDecimal originalQuantity,
                                 BigDecimal quantity, Scaling scaling, BigDecimal unitPrice, BigDecimal amount,
                                 String ruleDescription, boolean pending, CostBasis costBasis, MaterialCostMode costMode,
                                 boolean counted, String includedIn, String note) {
        public MaterialResult(Long materialId, String name, String typeName, String unitCode, BigDecimal originalQuantity,
                              BigDecimal quantity, Scaling scaling, BigDecimal unitPrice, BigDecimal amount,
                              String ruleDescription, boolean pending, CostBasis costBasis) {
            this(materialId, name, typeName, unitCode, originalQuantity, quantity, scaling, unitPrice, amount, ruleDescription, pending,
                    costBasis, costBasis == CostBasis.PER_PRODUCT ? MaterialCostMode.MANUAL : MaterialCostMode.AUTOMATIC, true, null, null);
        }
        MaterialResult as(MaterialCostMode mode, boolean counted, String includedIn, String note) {
            return new MaterialResult(materialId, name, typeName, unitCode, originalQuantity, quantity, scaling, unitPrice, amount,
                    ruleDescription, pending, costBasis, mode, counted, includedIn, note);
        }
    }

    /** Importe de un concepto de presupuesto (interno). estimated: escalado por medidas, no confirmado por el proveedor. */
    public record CostItemResult(Long id, String concept, CostItemType type, Long supplierId, String supplierName,
                                 BigDecimal unitAmount, BigDecimal quantity, BigDecimal originalAmount, BigDecimal amount,
                                 ItemScaling scaling, BigDecimal factor, boolean estimated, boolean overridden, boolean pending) {}

    /** Importe de mano de obra fija (interno). */
    public record LaborResult(LaborConcept concept, String label, BigDecimal amount, Long supplierId, String supplierName, boolean pending) {}

    /** Importe de la opción elegida (interno). materialId null = sin selección. */
    public record OptionResult(Long optionId, OptionKind kind, String label, OptionPricing pricing, Long materialId, String materialName,
                               String typeName, BigDecimal quantity, String unitCode, BigDecimal unitPrice, BigDecimal amount,
                               String ruleDescription, boolean pending) {}

    /** Resultado del ajuste por medidas personalizadas. Medidas en la unidad del producto. */
    public record CustomResult(Dimension referenceDimension, String unit, BigDecimal originalMeasure, BigDecimal requestedMeasure,
                               BigDecimal factor, AdjustmentMethod method, ReferenceSource source, BigDecimal referenceCost,
                               BigDecimal adjustedCost, BigDecimal difference, Dims originalDimensions, Dims requestedDimensions) {}

    /**
     * laborCost: mano de obra fija; materialsCost: materiales fijos; optionsCost: opciones elegidas.
     * personalizationAdjustment: en BASE_PLUS_OPTIONS, ajuste comercial sobre el precio base (puede ser negativo).
     */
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
            CustomResult custom,
            // ---- métodos de costo y precio
            CostMethod costMethod,
            PriceMethod priceMethod,
            PriceSource priceSource,
            /* false: algún costo económico está pendiente (la ganancia no se puede calcular). */
            boolean costKnown,
            List<CostItemResult> costItems,
            BigDecimal costItemsCost,
            BigDecimal logisticsCost,
            ChargeMode logisticsMode,
            /* Precio sugerido por la estrategia comercial (null si falta el costo o la estrategia). */
            BigDecimal suggestedPrice,
            BigDecimal manualPrice,
            /* Ganancia / costo × 100 (incremento real sobre costo). */
            BigDecimal estimatedMarkupPercent,
            // ---- producto base personalizable
            List<LaborResult> labor,
            BigDecimal laborCost,
            List<OptionResult> options,
            BigDecimal optionsCost,
            PricingMode pricingMode,
            BigDecimal basePrice,
            BigDecimal personalizationAdjustment) {}
}
