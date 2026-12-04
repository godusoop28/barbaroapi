package com.barbaro.api.pricing;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static com.barbaro.api.pricing.PricingModel.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Motor de precios (función pura). Todos los importes son ilustrativos. */
class PricingEngineTest {
    private final PricingEngine engine = new PricingEngine();

    private static BigDecimal bd(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    private static ProductData product(String unit, String length, CustomConfig custom) {
        return new ProductData(1L, "SOF-001-3P", null, null, BigDecimal.ZERO, ChargeMode.IN_COST, BigDecimal.ZERO, ChargeMode.IN_COST,
                unit, new Dims(bd(length), bd("100"), bd("80"), null), custom);
    }

    private static CustomConfig supplier(String cost) {
        return new CustomConfig(true, Dimension.LENGTH, AdjustmentMethod.PROPORTIONAL, ReferenceSource.SUPPLIER, bd(cost), null, null);
    }

    private static CustomConfig materials(AdjustmentMethod method) {
        return new CustomConfig(true, Dimension.LENGTH, method, ReferenceSource.MATERIALS, null, null, null);
    }

    private static MaterialLine line(long id, String unit, String qty, String price, Scaling scaling, RuleData rule) {
        return new MaterialLine(id, "Material " + id, "Tipo", unit, unit, bd(qty), scaling, bd(price), true, rule);
    }

    private static RuleData rule(RuleType type, BaseType base, String value, String reference, String unit) {
        return new RuleData(9L, "Regla", type, base, bd(value), bd(reference), unit, false);
    }

    private PricingResult run(ProductData p, List<MaterialLine> lines, CustomRequest custom) {
        return engine.calculate(new PricingInput(p, lines, custom, MarkupStrategy.MARKUP_ON_COST, bd("50"), false, bd("16"), 1, null, null));
    }

    private static CustomRequest length(String unit, String value) {
        return new CustomRequest(unit, bd(value), null, null, null);
    }

    private static MaterialLine carpenter(long id, String cost, Scaling scaling) {
        // El precio por unidad del material (si existiera) y las reglas no intervienen
        return new MaterialLine(id, "Nogal", "Madera", "PZA", "PZA", null, scaling, bd("999"), true,
                rule(RuleType.PERCENTAGE, BaseType.MATERIAL_UNIT_PRICE, "15", null, null), CostBasis.PER_PRODUCT, bd(cost));
    }

    // ------------------------------------------------------------------ precio del carpintero por mueble

    @Test
    void carpenterPricePerProductIsUsedAsIsWithoutQuantity() {
        var r = run(product("m", "2", null), List.of(carpenter(1, "12000", Scaling.LINEAR), line(2, "ML", "8", "400", Scaling.LINEAR, null)), null);
        assertThat(r.valid()).isTrue();
        assertThat(r.materials().get(0).amount()).isEqualByComparingTo("12000");
        assertThat(r.materials().get(0).costBasis()).isEqualTo(CostBasis.PER_PRODUCT);
        assertThat(r.materialsCost()).isEqualByComparingTo("15200"); // 12000 + 8 × 400
        assertThat(r.steps()).anyMatch(s -> "Nogal".equals(s.label()) && s.detail().contains("Importe manual"));
    }

    @Test
    void missingCarpenterPriceIsPendingNotZero() {
        var r = run(product("m", "2", null), List.of(carpenter(1, null, Scaling.LINEAR)), null);
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).extracting(Issue::code).containsExactly("PRODUCT_COST_PENDING");
        assertThat(r.materials().get(0).pending()).isTrue();
        assertThat(r.materials().get(0).amount()).isNull();
    }

    @Test
    void carpenterPriceScalesOnlyWithComponentMethodAndItsScaling() {
        var p = product("m", "2", materials(AdjustmentMethod.BY_COMPONENTS));
        var linear = run(p, List.of(carpenter(1, "10000", Scaling.LINEAR)), length("m", "2.4"));
        assertThat(linear.custom().adjustedCost()).isEqualByComparingTo("12000");
        var fixed = run(p, List.of(carpenter(1, "10000", Scaling.FIXED)), length("m", "2.4"));
        assertThat(fixed.custom().adjustedCost()).isEqualByComparingTo("10000");
    }

    // ------------------------------------------------------------------ regla de tres

    @Test
    void supplierCost30000From3mTo270And330() {
        var p = product("m", "3", supplier("30000"));
        var shorter = run(p, List.of(), length("m", "2.70"));
        assertThat(shorter.valid()).isTrue();
        assertThat(shorter.custom().adjustedCost()).isEqualByComparingTo("27000");
        assertThat(shorter.manufacturingCost()).isEqualByComparingTo("27000");
        var longer = run(p, List.of(), length("m", "3.30"));
        assertThat(longer.custom().adjustedCost()).isEqualByComparingTo("33000");
        assertThat(longer.custom().factor()).isEqualByComparingTo("1.1");
    }

    @Test
    void supplierCost20000From250To220() {
        var r = run(product("m", "2.50", supplier("20000")), List.of(), length("m", "2.20"));
        assertThat(r.custom().adjustedCost()).isEqualByComparingTo("17600");
    }

    @Test
    void convertsCentimetersToMeters() {
        var r = run(product("cm", "300", supplier("30000")), List.of(), length("m", "2.70"));
        assertThat(r.valid()).isTrue();
        assertThat(r.custom().requestedMeasure()).isEqualByComparingTo("270");
        assertThat(r.custom().adjustedCost()).isEqualByComparingTo("27000");
    }

    @Test
    void equalMeasureKeepsSameCost() {
        var r = run(product("m", "3", supplier("30000")), List.of(), length("cm", "300"));
        assertThat(r.custom().factor()).isEqualByComparingTo("1");
        assertThat(r.custom().adjustedCost()).isEqualByComparingTo("30000");
    }

    @Test
    void zeroOriginalMeasureIsAControlledError() {
        var r = run(product("m", "0", supplier("30000")), List.of(), length("m", "2.70"));
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).extracting(Issue::code).contains("INVALID_ORIGINAL_MEASURE");
        var nullOriginal = run(product("m", null, supplier("30000")), List.of(), length("m", "2.70"));
        assertThat(nullOriginal.valid()).isFalse();
    }

    @Test
    void invalidRequestedMeasureIsRejected() {
        var r = run(product("m", "3", supplier("30000")), List.of(), length("m", "0"));
        assertThat(r.valid()).isFalse();
        var unit = run(product("m", "3", supplier("30000")), List.of(), length("yd", "2"));
        assertThat(unit.valid()).isFalse();
    }

    @Test
    void customDisabledRejectsRequest() {
        var r = run(product("m", "3", null), List.of(line(1, "PZA", "1", "1000", Scaling.LINEAR, null)), length("m", "2.70"));
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).extracting(Issue::code).contains("CUSTOM_DISABLED");
    }

    @Test
    void proportionalOverMaterialsNeverSumsSupplierCost() {
        var lines = List.of(line(1, "PZA", "1", "20000", Scaling.LINEAR, null), line(2, "SRV", "1", "10000", Scaling.FIXED, null));
        var r = run(product("m", "3", materials(AdjustmentMethod.PROPORTIONAL)), lines, length("m", "2.70"));
        assertThat(r.custom().referenceCost()).isEqualByComparingTo("30000");
        assertThat(r.custom().adjustedCost()).isEqualByComparingTo("27000");
    }

    @Test
    void byComponentsScalesOnlyScalableQuantities() {
        var lines = List.of(line(1, "ML", "10", "2000", Scaling.LINEAR, null), line(2, "SRV", "1", "5000", Scaling.FIXED, null));
        var r = run(product("m", "3", materials(AdjustmentMethod.BY_COMPONENTS)), lines, length("m", "2.70"));
        assertThat(r.valid()).isTrue();
        assertThat(r.custom().adjustedCost()).isEqualByComparingTo("23000");
        assertThat(r.materials().get(0).quantity()).isEqualByComparingTo("9");
        assertThat(r.materials().get(1).quantity()).isEqualByComparingTo("1");
    }

    @Test
    void byComponentsWithSupplierSourceIsAConflict() {
        var cfg = new CustomConfig(true, Dimension.LENGTH, AdjustmentMethod.BY_COMPONENTS, ReferenceSource.SUPPLIER, bd("30000"), null, null);
        var r = run(product("m", "3", cfg), List.of(), length("m", "2.70"));
        assertThat(r.valid()).isFalse();
    }

    @Test
    void measureOutsideLimitsIsRejected() {
        var cfg = new CustomConfig(true, Dimension.LENGTH, AdjustmentMethod.PROPORTIONAL, ReferenceSource.SUPPLIER, bd("30000"), bd("2"), bd("3.5"));
        assertThat(run(product("m", "3", cfg), List.of(), length("m", "4")).valid()).isFalse();
        assertThat(run(product("m", "3", cfg), List.of(), length("m", "3.4")).valid()).isTrue();
    }

    @Test
    void customAdjustmentFeedsSalePrice() {
        var r = run(product("m", "3", supplier("30000")), List.of(), length("m", "2.70"));
        assertThat(r.unitPrice()).isEqualByComparingTo("40500.00"); // 27,000 × 1.5
    }

    // ------------------------------------------------------------------ reglas por material

    @Test
    void materialWithoutRuleUsesItsPrice() {
        var r = run(product("cm", "300", null), List.of(line(1, "ML", "11", "400", Scaling.LINEAR, null)), null);
        assertThat(r.materialsCost()).isEqualByComparingTo("4400");
        assertThat(r.unitPrice()).isEqualByComparingTo("6600.00");
    }

    @Test
    void rulesHaveExplicitBases() {
        var p = product("cm", "300", null);
        assertThat(run(p, List.of(line(1, "ML", "10", "400", Scaling.LINEAR, rule(RuleType.UNIT_PRICE, BaseType.NONE, "500", null, "ML"))), null)
                .materialsCost()).isEqualByComparingTo("5000");
        assertThat(run(p, List.of(line(1, "ML", "10", "400", Scaling.LINEAR, rule(RuleType.PERCENTAGE, BaseType.MATERIAL_UNIT_PRICE, "15", null, null))), null)
                .materialsCost()).isEqualByComparingTo("4600");
        assertThat(run(p, List.of(line(1, "ML", "10", "400", Scaling.LINEAR, rule(RuleType.PERCENTAGE, BaseType.REFERENCE_PRICE, "30", "500", null))), null)
                .materialsCost()).isEqualByComparingTo("6500");
        assertThat(run(p, List.of(line(1, "ML", "10", "400", Scaling.LINEAR, rule(RuleType.FIXED_AMOUNT, BaseType.NONE, "800", null, null))), null)
                .materialsCost()).isEqualByComparingTo("4800");
        assertThat(run(p, List.of(line(1, "ML", "10", "400", Scaling.LINEAR, rule(RuleType.PER_UNIT, BaseType.CONSUMED_QUANTITY, "350", null, "ML"))), null)
                .materialsCost()).isEqualByComparingTo("7500");
        assertThat(run(p, List.of(line(1, "ML", "10", "400", Scaling.LINEAR, rule(RuleType.NO_CHANGE, BaseType.NONE, "0", null, null))), null)
                .materialsCost()).isEqualByComparingTo("4000");
    }

    @Test
    void referencePriceRuleWorksEvenWithoutMaterialPrice() {
        var r = run(product("cm", "300", null), List.of(line(1, "ML", "10", null, Scaling.LINEAR,
                rule(RuleType.PERCENTAGE, BaseType.REFERENCE_PRICE, "30", "500", null))), null);
        assertThat(r.valid()).isTrue();
        assertThat(r.materialsCost()).isEqualByComparingTo("6500");
    }

    @Test
    void pendingMaterialPriceBlocksWithClearMessage() {
        var r = run(product("cm", "300", null), List.of(line(1, "PZA", "1", null, Scaling.LINEAR, null)), null);
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).extracting(Issue::code).contains("MATERIAL_PENDING");
        assertThat(r.errors().get(0).message()).contains("Falta configurar el precio del material");
    }

    @Test
    void unitMismatchAndLegacyRulesAreErrors() {
        var mismatch = new MaterialLine(1L, "Tela", "Tela", "ML", "M2", bd("10"), Scaling.LINEAR, bd("400"), true, null);
        assertThat(run(product("cm", "300", null), List.of(mismatch), null).errors()).extracting(Issue::code).contains("UNIT_MISMATCH");
        var legacy = line(1, "ML", "10", "400", Scaling.LINEAR, rule(RuleType.MATERIAL_SUBSTITUTION, BaseType.NONE, "0", null, null));
        assertThat(run(product("cm", "300", null), List.of(legacy), null).valid()).isFalse();
    }

    @Test
    void noCompositionIsAnError() {
        var r = run(product("cm", "300", null), List.of(), null);
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).extracting(Issue::code).contains("NO_COMPOSITION");
    }

    @Test
    void freightModesAndMarginStrategy() {
        var p = new ProductData(1L, "X", MarkupStrategy.MARGIN_ON_SALE, bd("40"), bd("500"), ChargeMode.SEPARATE_CHARGE,
                bd("1000"), ChargeMode.ABSORBED, "cm", new Dims(bd("100"), null, null, null), null);
        var r = engine.calculate(new PricingInput(p, List.of(line(1, "PZA", "1", "6000", Scaling.LINEAR, null)), null,
                MarkupStrategy.MARKUP_ON_COST, bd("50"), true, bd("16"), 2, null, null));
        assertThat(r.unitPrice()).isEqualByComparingTo("10000.00"); // 6,000 / (1 − 0.40)
        assertThat(r.totalCost()).isEqualByComparingTo("7000"); // flete absorbido
        assertThat(r.separatePackaging()).isEqualByComparingTo("1000.00"); // 500 × 2
        assertThat(r.taxAmount()).isEqualByComparingTo("3200.00");
    }

    @Test
    void taxOnlyWhenToggleIsOn() {
        var p = product("cm", "300", null);
        var off = engine.calculate(new PricingInput(p, List.of(line(1, "PZA", "1", "1000", Scaling.LINEAR, null)), null,
                MarkupStrategy.MARKUP_ON_COST, bd("50"), false, bd("16"), 1, null, null));
        assertThat(off.taxAmount()).isEqualByComparingTo("0");
        assertThat(off.total()).isEqualByComparingTo("1500.00");
    }
}
