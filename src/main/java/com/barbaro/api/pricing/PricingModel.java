package com.barbaro.api.pricing;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Modelo de entrada/salida del motor de precios. Es independiente de JPA para que el motor sea
 * una función pura, reutilizable y fácil de probar.
 */
public final class PricingModel {
    private PricingModel() {}

    public enum PricingMode { COST_PLUS, FIXED_PRICE }
    public enum ChargeMode { IN_COST, SEPARATE_CHARGE, ABSORBED }
    public enum MarkupStrategy { MARKUP_ON_COST, MARGIN_ON_SALE }
    public enum TargetType { OPTION, MATERIAL, GRADE }
    public enum RuleType { PERCENTAGE, FIXED_AMOUNT, PER_UNIT, PERCENT_OF_UNIT_PRICE, MATERIAL_SUBSTITUTION, REPLACE_COMPONENT, NO_CHANGE }
    public enum BaseType { BASE_COST, COMPONENT, MATERIAL_UNIT_PRICE, CONSUMED_QUANTITY, NONE }
    public enum ComponentType { WOOD, UPHOLSTERY, LABOR, HARDWARE, STONE, FINISH, OTHER }
    public enum DiscountType { PERCENT, AMOUNT }

    public record ProductData(Long id, String name, String baseCode, PricingMode pricingMode, BigDecimal baseCost,
                              BigDecimal fixedPrice, MarkupStrategy markupStrategy, BigDecimal markupPercent,
                              BigDecimal packagingCost, ChargeMode packagingMode, BigDecimal freightCost, ChargeMode freightMode,
                              BigDecimal specialCost, Map<ComponentType, BigDecimal> components) {}

    public record SizeData(Long id, String code, String name, BigDecimal baseCost, BigDecimal fixedPrice) {}

    public record OptionData(Long id, String code, String name, Long materialId, String materialName,
                             BigDecimal materialUnitPrice, String materialUnitCode, Long gradeId) {}

    public record ConsumptionData(BigDecimal quantity, String unitCode, boolean includedInBase, OptionData standardOption) {}

    public record AttributeSelection(Long attributeId, String attributeName, boolean affectsPrice, OptionData option,
                                     ConsumptionData consumption) {}

    public record RuleData(Long id, String name, TargetType targetType, Long targetId, Long productId, Long sizeId,
                           RuleType ruleType, BaseType baseType, ComponentType componentType, BigDecimal value,
                           String unitCode, int priority, boolean stackable) {}

    public record PricingInput(ProductData product, SizeData size, List<AttributeSelection> selections, List<RuleData> rules,
                               BigDecimal saleOverride, BigDecimal costOverride,
                               MarkupStrategy globalMarkupStrategy, BigDecimal globalMarkupPercent, BigDecimal taxRate,
                               int quantity, DiscountType discountType, BigDecimal discountValue, List<Issue> preErrors) {}

    public record Issue(String code, String message, Long attributeId) {}

    /** Paso del desglose. kind: COST (interno), PRICE (comercial), INFO. */
    public record Step(String kind, String label, String detail, BigDecimal amount) {}

    public record PricingResult(
            boolean valid,
            List<Issue> errors,
            List<Issue> warnings,
            List<Step> steps,
            PricingMode pricingMode,
            BigDecimal baseCost,
            BigDecimal substitutions,
            BigDecimal increments,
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
            BigDecimal taxRate,
            BigDecimal taxAmount,
            BigDecimal total,
            BigDecimal separateFreight,
            BigDecimal separatePackaging,
            BigDecimal estimatedProfit,
            BigDecimal estimatedMarginPercent) {}
}
