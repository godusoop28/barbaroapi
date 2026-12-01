package com.barbaro.api.pricing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.barbaro.api.pricing.PricingModel.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas del motor de precios. Los importes son ILUSTRATIVOS y no representan reglas
 * comerciales definitivas de BÁRBARO.
 */
class PricingEngineTest {

    private final PricingEngine engine = new PricingEngine();

    // ---------------------------------------------------------------- fixtures
    static final Long PRODUCT = 1L, SIZE_3P = 10L, SIZE_2P = 11L;
    static final Long ATTR_WOOD = 100L, ATTR_FABRIC = 101L, ATTR_COLOR = 102L;
    static final Long OPT_ENCINO = 200L, OPT_NOGAL = 201L, OPT_STD = 210L, OPT_PREMIUM = 211L, OPT_LINO = 212L, OPT_GRIS = 220L;
    static final Long MAT_TELA_STD = 300L, MAT_LINO = 301L;
    static final Long GRADE_PREMIUM = 400L;

    static BigDecimal d(String v) { return new BigDecimal(v); }

    static ProductData product(PricingMode mode, String baseCost, String fixed, Map<ComponentType, BigDecimal> comps,
                               String packaging, ChargeMode pm, String freight, ChargeMode fm) {
        return new ProductData(PRODUCT, "Sofá 001", "SOF-001", mode, baseCost == null ? null : d(baseCost),
                fixed == null ? null : d(fixed), null, null, d(packaging), pm, d(freight), fm, BigDecimal.ZERO, comps);
    }

    static ProductData costPlus(String baseCost) {
        return product(PricingMode.COST_PLUS, baseCost, null, Map.of(), "0", ChargeMode.IN_COST, "0", ChargeMode.IN_COST);
    }

    static SizeData size3p() { return new SizeData(SIZE_3P, "3P", "Tres plazas", null, null); }

    static OptionData opt(Long id, String code, String name) { return new OptionData(id, code, name, null, null, null, null, null); }

    static OptionData matOpt(Long id, String code, String name, Long matId, String price, Long grade) {
        return new OptionData(id, code, name, matId, name, d(price), "ML", grade);
    }

    static AttributeSelection wood(OptionData o) { return new AttributeSelection(ATTR_WOOD, "Madera", true, o, null); }

    static AttributeSelection fabric(OptionData o, ConsumptionData c) { return new AttributeSelection(ATTR_FABRIC, "Tapicería", true, o, c); }

    static RuleData rule(Long id, TargetType tt, Long target, RuleType type, BaseType base, String value) {
        return new RuleData(id, "Regla " + id, tt, target, null, null, type, base, null, d(value), null, 100, false);
    }

    static PricingInput input(ProductData p, SizeData s, List<AttributeSelection> sels, List<RuleData> rules,
                              MarkupStrategy ms, String pct, int qty, DiscountType dt, String dv) {
        return new PricingInput(p, s, sels, rules, null, null, ms, pct == null ? null : d(pct), d("16"), qty, dt,
                dv == null ? null : d(dv), List.of());
    }

    // ---------------------------------------------------------------- caso ilustrativo del documento
    @Test
    @DisplayName("Caso ilustrativo: sofá 3 plazas → total $46,862.55")
    void illustrativeCase() {
        ProductData p = product(PricingMode.COST_PLUS, "20000", null, Map.of(), "500", ChargeMode.IN_COST, "1000", ChargeMode.IN_COST);
        ConsumptionData c = new ConsumptionData(d("11"), "ML", true, opt(OPT_STD, "STD", "Estándar"));
        List<RuleData> rules = List.of(
                rule(1L, TargetType.OPTION, OPT_NOGAL, RuleType.PERCENTAGE, BaseType.BASE_COST, "15"),
                rule(2L, TargetType.OPTION, OPT_PREMIUM, RuleType.PER_UNIT, BaseType.CONSUMED_QUANTITY, "350"));
        PricingResult r = engine.calculate(input(p, size3p(),
                List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal")), fabric(opt(OPT_PREMIUM, "PRE", "Premium"), c)),
                rules, MarkupStrategy.MARKUP_ON_COST, "50", 1, DiscountType.PERCENT, "5"));

        assertThat(r.valid()).as(r.errors().toString()).isTrue();
        assertThat(r.increments()).isEqualByComparingTo("6850.00"); // 3,000 + 3,850
        assertThat(r.manufacturingCost()).isEqualByComparingTo("26850.00");
        assertThat(r.totalCost()).isEqualByComparingTo("28350.00");
        assertThat(r.unitPrice()).isEqualByComparingTo("42525.00");
        assertThat(r.discountAmount()).isEqualByComparingTo("2126.25");
        assertThat(r.netAmount()).isEqualByComparingTo("40398.75");
        assertThat(r.taxAmount()).isEqualByComparingTo("6463.80");
        assertThat(r.total()).isEqualByComparingTo("46862.55");
        assertThat(r.steps()).anyMatch(s -> s.amount() != null && s.amount().compareTo(d("3000.00")) == 0);
        assertThat(r.steps()).anyMatch(s -> s.amount() != null && s.amount().compareTo(d("3850.00")) == 0);
    }

    // ---------------------------------------------------------------- márgenes
    @Nested
    class Markup {
        @Test
        void markupOnCost50() {
            PricingResult r = engine.calculate(input(costPlus("10000"), null, List.of(), List.of(), MarkupStrategy.MARKUP_ON_COST, "50", 1, null, null));
            assertThat(r.unitPrice()).isEqualByComparingTo("15000.00");
        }

        @Test
        void marginOnSale50() {
            PricingResult r = engine.calculate(input(costPlus("10000"), null, List.of(), List.of(), MarkupStrategy.MARGIN_ON_SALE, "50", 1, null, null));
            assertThat(r.unitPrice()).isEqualByComparingTo("20000.00");
            assertThat(r.estimatedProfit()).isEqualByComparingTo("10000.00");
            assertThat(r.estimatedMarginPercent()).isEqualByComparingTo("50.00");
        }

        @Test
        void marginMustBeBelow100() {
            PricingResult r = engine.calculate(input(costPlus("10000"), null, List.of(), List.of(), MarkupStrategy.MARGIN_ON_SALE, "100", 1, null, null));
            assertThat(r.valid()).isFalse();
            assertThat(r.errors()).extracting(Issue::code).contains("INVALID_MARGIN");
        }

        @Test
        void missingMarkupBlocks() {
            PricingResult r = engine.calculate(input(costPlus("10000"), null, List.of(), List.of(), null, null, 1, null, null));
            assertThat(r.valid()).isFalse();
            assertThat(r.errors()).extracting(Issue::code).contains("MISSING_MARKUP");
        }

        @Test
        void productOverrideWinsOverGlobal() {
            ProductData p = new ProductData(PRODUCT, "X", "X-1", PricingMode.COST_PLUS, d("1000"), null,
                    MarkupStrategy.MARKUP_ON_COST, d("100"), BigDecimal.ZERO, ChargeMode.IN_COST, BigDecimal.ZERO, ChargeMode.IN_COST, BigDecimal.ZERO, Map.of());
            PricingResult r = engine.calculate(input(p, null, List.of(), List.of(), MarkupStrategy.MARKUP_ON_COST, "50", 1, null, null));
            assertThat(r.unitPrice()).isEqualByComparingTo("2000.00");
        }
    }

    // ---------------------------------------------------------------- tipos de regla
    @Nested
    class RuleTypes {
        @Test
        void percentageOnWoodComponentOnly() {
            ProductData p = product(PricingMode.COST_PLUS, "20000", null, Map.of(ComponentType.WOOD, d("6000")), "0", ChargeMode.IN_COST, "0", ChargeMode.IN_COST);
            RuleData r = new RuleData(1L, "Nogal sobre madera", TargetType.OPTION, OPT_NOGAL, null, null, RuleType.PERCENTAGE,
                    BaseType.COMPONENT, ComponentType.WOOD, d("15"), null, 100, false);
            PricingResult res = engine.calculate(input(p, null, List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))), List.of(r),
                    MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.increments()).isEqualByComparingTo("900.00"); // 15% de 6,000 (no del costo total)
        }

        @Test
        void percentageOnMissingComponentIsError() {
            RuleData r = new RuleData(1L, "Nogal", TargetType.OPTION, OPT_NOGAL, null, null, RuleType.PERCENTAGE,
                    BaseType.COMPONENT, ComponentType.WOOD, d("15"), null, 100, false);
            PricingResult res = engine.calculate(input(costPlus("20000"), null, List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))), List.of(r),
                    MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.errors()).extracting(Issue::code).contains("MISSING_COMPONENT");
        }

        @Test
        void fixedAmount() {
            PricingResult res = engine.calculate(input(costPlus("1000"), null, List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))),
                    List.of(rule(1L, TargetType.OPTION, OPT_NOGAL, RuleType.FIXED_AMOUNT, BaseType.NONE, "250.50")),
                    MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.manufacturingCost()).isEqualByComparingTo("1250.50");
        }

        @Test
        void perUnitUsesSizeConsumption() {
            ConsumptionData twoSeats = new ConsumptionData(d("8"), "ML", true, opt(OPT_STD, "STD", "Estándar"));
            ConsumptionData modular = new ConsumptionData(d("15"), "ML", true, opt(OPT_STD, "STD", "Estándar"));
            RuleData r = rule(1L, TargetType.OPTION, OPT_PREMIUM, RuleType.PER_UNIT, BaseType.CONSUMED_QUANTITY, "350");
            var a = engine.calculate(input(costPlus("10000"), null, List.of(fabric(opt(OPT_PREMIUM, "PRE", "Premium"), twoSeats)), List.of(r), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            var b = engine.calculate(input(costPlus("10000"), null, List.of(fabric(opt(OPT_PREMIUM, "PRE", "Premium"), modular)), List.of(r), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(a.increments()).isEqualByComparingTo("2800.00");
            assertThat(b.increments()).isEqualByComparingTo("5250.00");
        }

        @Test
        void perUnitWithUnitMismatchIsError() {
            ConsumptionData c = new ConsumptionData(d("8"), "M2", false, null);
            RuleData r = new RuleData(1L, "Por metro", TargetType.OPTION, OPT_PREMIUM, null, null, RuleType.PER_UNIT,
                    BaseType.CONSUMED_QUANTITY, null, d("350"), "ML", 100, false);
            var res = engine.calculate(input(costPlus("10000"), null, List.of(fabric(opt(OPT_PREMIUM, "PRE", "Premium"), c)), List.of(r), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.errors()).extracting(Issue::code).contains("UNIT_MISMATCH");
        }

        @Test
        void percentOfStandardUnitPrice() {
            OptionData std = matOpt(OPT_STD, "STD", "Tela estándar", MAT_TELA_STD, "400", null);
            ConsumptionData c = new ConsumptionData(d("11"), "ML", true, std);
            RuleData r = rule(1L, TargetType.GRADE, GRADE_PREMIUM, RuleType.PERCENT_OF_UNIT_PRICE, BaseType.MATERIAL_UNIT_PRICE, "30");
            OptionData premium = new OptionData(OPT_PREMIUM, "PRE", "Premium", null, null, null, null, GRADE_PREMIUM);
            var res = engine.calculate(input(costPlus("10000"), null, List.of(fabric(premium, c)), List.of(r), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.valid()).as(res.errors().toString()).isTrue();
            assertThat(res.increments()).isEqualByComparingTo("1320.00"); // 11 × 400 × 30%
        }

        @Test
        void substitutionWhenStandardIncludedAppliesOnlyDifference() {
            OptionData std = matOpt(OPT_STD, "STD", "Tela estándar", MAT_TELA_STD, "400", null);
            OptionData lino = matOpt(OPT_LINO, "LIN", "Lino arena", MAT_LINO, "650", GRADE_PREMIUM);
            ConsumptionData c = new ConsumptionData(d("11"), "ML", true, std);
            RuleData r = rule(1L, TargetType.MATERIAL, MAT_LINO, RuleType.MATERIAL_SUBSTITUTION, BaseType.NONE, "0");
            var res = engine.calculate(input(costPlus("20000"), null, List.of(fabric(lino, c)), List.of(r), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.substitutions()).isEqualByComparingTo("2750.00"); // 11 × (650 − 400)
            assertThat(res.manufacturingCost()).isEqualByComparingTo("22750.00");
        }

        @Test
        void substitutionWhenNotIncludedAddsFullMaterialCost() {
            OptionData lino = matOpt(OPT_LINO, "LIN", "Lino arena", MAT_LINO, "650", GRADE_PREMIUM);
            ConsumptionData c = new ConsumptionData(d("11"), "ML", false, null);
            RuleData r = rule(1L, TargetType.MATERIAL, MAT_LINO, RuleType.MATERIAL_SUBSTITUTION, BaseType.NONE, "0");
            var res = engine.calculate(input(costPlus("20000"), null, List.of(fabric(lino, c)), List.of(r), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.substitutions()).isEqualByComparingTo("7150.00"); // 11 × 650
        }

        @Test
        void replaceComponent() {
            ProductData p = product(PricingMode.COST_PLUS, "20000", null, Map.of(ComponentType.STONE, d("5000")), "0", ChargeMode.IN_COST, "0", ChargeMode.IN_COST);
            RuleData r = new RuleData(1L, "Mármol negro", TargetType.OPTION, OPT_NOGAL, null, null, RuleType.REPLACE_COMPONENT,
                    BaseType.COMPONENT, ComponentType.STONE, d("8000"), null, 100, false);
            var res = engine.calculate(input(p, null, List.of(new AttributeSelection(ATTR_WOOD, "Cubierta", true, opt(OPT_NOGAL, "MN", "Mármol negro"), null)),
                    List.of(r), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.manufacturingCost()).isEqualByComparingTo("23000.00");
        }

        @Test
        void noChangeRuleIsValid() {
            var res = engine.calculate(input(costPlus("1000"), null, List.of(wood(opt(OPT_ENCINO, "ENC", "Encino"))),
                    List.of(rule(1L, TargetType.OPTION, OPT_ENCINO, RuleType.NO_CHANGE, BaseType.NONE, "0")),
                    MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.valid()).isTrue();
            assertThat(res.manufacturingCost()).isEqualByComparingTo("1000.00");
        }
    }

    // ---------------------------------------------------------------- resolución y conflictos
    @Nested
    class Resolution {
        @Test
        void missingRuleForPriceAffectingAttributeBlocks() {
            var res = engine.calculate(input(costPlus("1000"), null, List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))), List.of(),
                    MarkupStrategy.MARKUP_ON_COST, "50", 1, null, null));
            assertThat(res.valid()).isFalse();
            assertThat(res.errors()).extracting(Issue::code).contains("MISSING_RULE");
        }

        @Test
        void nonPriceAttributeWithoutRuleIsFine() {
            var color = new AttributeSelection(ATTR_COLOR, "Color", false, opt(OPT_GRIS, "GRI", "Gris"), null);
            var res = engine.calculate(input(costPlus("1000"), null, List.of(color), List.of(), MarkupStrategy.MARKUP_ON_COST, "50", 1, null, null));
            assertThat(res.valid()).isTrue();
        }

        @Test
        void standardIncludedOptionNeedsNoRule() {
            ConsumptionData c = new ConsumptionData(d("11"), "ML", true, opt(OPT_STD, "STD", "Estándar"));
            var res = engine.calculate(input(costPlus("1000"), null, List.of(fabric(opt(OPT_STD, "STD", "Estándar"), c)), List.of(),
                    MarkupStrategy.MARKUP_ON_COST, "50", 1, null, null));
            assertThat(res.valid()).isTrue();
        }

        @Test
        void productSpecificRuleOverridesGlobal() {
            RuleData global = rule(1L, TargetType.OPTION, OPT_NOGAL, RuleType.PERCENTAGE, BaseType.BASE_COST, "15");
            RuleData specific = new RuleData(2L, "Nogal sofá", TargetType.OPTION, OPT_NOGAL, PRODUCT, null, RuleType.PERCENTAGE,
                    BaseType.BASE_COST, null, d("10"), null, 100, false);
            var res = engine.calculate(input(costPlus("1000"), null, List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))), List.of(global, specific),
                    MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.increments()).isEqualByComparingTo("100.00");
        }

        @Test
        void sizeSpecificRuleOverridesProduct() {
            RuleData prod = new RuleData(2L, "Nogal sofá", TargetType.OPTION, OPT_NOGAL, PRODUCT, null, RuleType.FIXED_AMOUNT, BaseType.NONE, null, d("100"), null, 100, false);
            RuleData sz = new RuleData(3L, "Nogal 3P", TargetType.OPTION, OPT_NOGAL, PRODUCT, SIZE_3P, RuleType.FIXED_AMOUNT, BaseType.NONE, null, d("300"), null, 100, false);
            var res3 = engine.calculate(input(costPlus("1000"), size3p(), List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))), List.of(prod, sz), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            var res2 = engine.calculate(input(costPlus("1000"), new SizeData(SIZE_2P, "2P", "Dos plazas", null, null), List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))), List.of(prod, sz), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res3.increments()).isEqualByComparingTo("300.00");
            assertThat(res2.increments()).isEqualByComparingTo("100.00");
        }

        @Test
        void optionRuleOverridesGradeRule() {
            OptionData lino = matOpt(OPT_LINO, "LIN", "Lino", MAT_LINO, "650", GRADE_PREMIUM);
            ConsumptionData c = new ConsumptionData(d("10"), "ML", false, null);
            RuleData grade = rule(1L, TargetType.GRADE, GRADE_PREMIUM, RuleType.PER_UNIT, BaseType.CONSUMED_QUANTITY, "350");
            RuleData option = rule(2L, TargetType.OPTION, OPT_LINO, RuleType.PER_UNIT, BaseType.CONSUMED_QUANTITY, "100");
            var res = engine.calculate(input(costPlus("1000"), null, List.of(fabric(lino, c)), List.of(grade, option), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.increments()).isEqualByComparingTo("1000.00");
        }

        @Test
        void ambiguousRulesBlock() {
            RuleData a = rule(1L, TargetType.OPTION, OPT_NOGAL, RuleType.PERCENTAGE, BaseType.BASE_COST, "15");
            RuleData b = rule(2L, TargetType.OPTION, OPT_NOGAL, RuleType.FIXED_AMOUNT, BaseType.NONE, "100");
            var res = engine.calculate(input(costPlus("1000"), null, List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))), List.of(a, b), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.valid()).isFalse();
            assertThat(res.errors()).extracting(Issue::code).contains("AMBIGUOUS_RULES");
        }

        @Test
        void stackableRulesAccumulate() {
            RuleData a = new RuleData(1L, "A", TargetType.OPTION, OPT_NOGAL, null, null, RuleType.PERCENTAGE, BaseType.BASE_COST, null, d("10"), null, 1, true);
            RuleData b = new RuleData(2L, "B", TargetType.OPTION, OPT_NOGAL, null, null, RuleType.FIXED_AMOUNT, BaseType.NONE, null, d("50"), null, 2, true);
            var res = engine.calculate(input(costPlus("1000"), null, List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))), List.of(a, b), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.increments()).isEqualByComparingTo("150.00");
        }

        @Test
        void preErrorsInvalidate() {
            var in = new PricingInput(costPlus("1000"), null, List.of(), List.of(), null, null, MarkupStrategy.MARKUP_ON_COST, d("50"),
                    d("16"), 1, null, null, List.of(new Issue("INCOMPATIBLE", "Combinación no permitida", null)));
            assertThat(engine.calculate(in).valid()).isFalse();
        }

        @Test
        void missingBaseCostBlocks() {
            var res = engine.calculate(input(costPlus(null), null, List.of(), List.of(), MarkupStrategy.MARKUP_ON_COST, "50", 1, null, null));
            assertThat(res.errors()).extracting(Issue::code).contains("MISSING_BASE_COST");
        }
    }

    // ---------------------------------------------------------------- flete, embalaje, cantidades, descuentos, IVA
    @Nested
    class Charges {
        @Test
        void separateChargesAreNotMarkedUp() {
            ProductData p = product(PricingMode.COST_PLUS, "10000", null, Map.of(), "500", ChargeMode.SEPARATE_CHARGE, "1000", ChargeMode.SEPARATE_CHARGE);
            var res = engine.calculate(input(p, null, List.of(), List.of(), MarkupStrategy.MARKUP_ON_COST, "50", 2, null, null));
            assertThat(res.unitPrice()).isEqualByComparingTo("15000.00");
            assertThat(res.separateFreight()).isEqualByComparingTo("2000.00");
            assertThat(res.separatePackaging()).isEqualByComparingTo("1000.00");
            assertThat(res.totalCost()).isEqualByComparingTo("10000.00");
        }

        @Test
        void absorbedChargesReduceProfitOnly() {
            ProductData p = product(PricingMode.COST_PLUS, "10000", null, Map.of(), "0", ChargeMode.IN_COST, "1000", ChargeMode.ABSORBED);
            var res = engine.calculate(input(p, null, List.of(), List.of(), MarkupStrategy.MARKUP_ON_COST, "50", 1, null, null));
            assertThat(res.unitPrice()).isEqualByComparingTo("15000.00");
            assertThat(res.totalCost()).isEqualByComparingTo("11000.00");
            assertThat(res.estimatedProfit()).isEqualByComparingTo("4000.00");
        }

        @Test
        void multipleQuantities() {
            var res = engine.calculate(input(costPlus("1000"), null, List.of(), List.of(), MarkupStrategy.MARKUP_ON_COST, "50", 3, null, null));
            assertThat(res.grossAmount()).isEqualByComparingTo("4500.00");
            assertThat(res.taxAmount()).isEqualByComparingTo("720.00");
            assertThat(res.total()).isEqualByComparingTo("5220.00");
        }

        @Test
        void amountDiscountCannotExceedGross() {
            var res = engine.calculate(input(costPlus("1000"), null, List.of(), List.of(), MarkupStrategy.MARKUP_ON_COST, "0", 1, DiscountType.AMOUNT, "5000"));
            assertThat(res.valid()).isFalse();
            assertThat(res.errors()).extracting(Issue::code).contains("INVALID_DISCOUNT");
        }

        @Test
        void roundingHalfUpOnCents() {
            // 333.335 → precio con incremento 0%: costo con 4 decimales → 333.34
            var res = engine.calculate(input(costPlus("333.335"), null, List.of(), List.of(), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.unitPrice()).isEqualByComparingTo("333.34");
            // IVA de 0.05 al 16% = 0.008 → 0.01
            var r2 = engine.calculate(input(costPlus("0.05"), null, List.of(), List.of(), MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(r2.taxAmount()).isEqualByComparingTo("0.01");
        }
    }

    // ---------------------------------------------------------------- precio fijo y precios especiales
    @Nested
    class FixedAndOverrides {
        @Test
        void fixedPriceModeIgnoresMarkup() {
            ProductData p = product(PricingMode.FIXED_PRICE, "6000", "12000", Map.of(), "0", ChargeMode.IN_COST, "0", ChargeMode.IN_COST);
            var res = engine.calculate(input(p, null, List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))),
                    List.of(rule(1L, TargetType.OPTION, OPT_NOGAL, RuleType.PERCENTAGE, BaseType.BASE_COST, "10")),
                    MarkupStrategy.MARKUP_ON_COST, "50", 1, null, null));
            assertThat(res.valid()).isTrue();
            assertThat(res.unitPrice()).isEqualByComparingTo("13200.00"); // 12,000 + 10% del precio fijo
            assertThat(res.markupStrategy()).isNull();
            assertThat(res.estimatedProfit()).isEqualByComparingTo("7200.00");
        }

        @Test
        void sizeFixedPriceWins() {
            ProductData p = product(PricingMode.FIXED_PRICE, null, "12000", Map.of(), "0", ChargeMode.IN_COST, "0", ChargeMode.IN_COST);
            var res = engine.calculate(input(p, new SizeData(SIZE_3P, "K", "King", null, d("18000")), List.of(), List.of(), null, null, 1, null, null));
            assertThat(res.unitPrice()).isEqualByComparingTo("18000.00");
        }

        @Test
        void saleOverrideReplacesPriceAndToleratesMissingRules() {
            var in = new PricingInput(costPlus("1000"), null, List.of(wood(opt(OPT_NOGAL, "NOG", "Nogal"))), List.of(), d("2500"), null,
                    MarkupStrategy.MARKUP_ON_COST, d("50"), d("16"), 1, null, null, List.of());
            var res = engine.calculate(in);
            assertThat(res.valid()).isTrue();
            assertThat(res.unitPrice()).isEqualByComparingTo("2500.00");
            assertThat(res.warnings()).extracting(Issue::code).contains("MISSING_RULE");
        }

        @Test
        void sizeBaseCostOverridesProduct() {
            var res = engine.calculate(input(costPlus("1000"), new SizeData(SIZE_3P, "3P", "Tres plazas", d("1800"), null), List.of(), List.of(),
                    MarkupStrategy.MARKUP_ON_COST, "0", 1, null, null));
            assertThat(res.baseCost()).isEqualByComparingTo("1800.00");
        }
    }

    @Test
    void stepsAreProduced() {
        var res = engine.calculate(input(costPlus("1000"), null, new ArrayList<>(), List.of(), MarkupStrategy.MARKUP_ON_COST, "50", 1, null, null));
        assertThat(res.steps()).extracting(Step::label).contains("Costo base de fabricación", "Costo total", "Precio unitario", "Subtotal", "Total");
    }
}
