package com.barbaro.api.pricing;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static com.barbaro.api.pricing.PricingModel.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integración de los métodos de costo y precio (presupuestos, precio manual, flete+emplaye combinado) con el
 * producto base personalizable (mano de obra fija, opciones de tela/madera, precio base + ajustes).
 * Verifica que ningún concepto se sume dos veces.
 */
class IntegratedMethodsTest {

    private final PricingEngine engine = new PricingEngine();

    private static BigDecimal bd(String v) { return new BigDecimal(v); }

    private static ProductData product(CostMethod cost, PriceMethod price, BigDecimal manual, PricingMode mode, BigDecimal base,
                                       BigDecimal logistics, ChargeMode logisticsMode) {
        return new ProductData(1L, "SOF-001", MarkupStrategy.MARKUP_ON_COST, bd("50"), BigDecimal.ZERO, ChargeMode.IN_COST,
                BigDecimal.ZERO, ChargeMode.IN_COST, logistics, logisticsMode, "cm", new Dims(bd("200"), bd("90"), bd("80"), null), null,
                cost, price, manual, mode, base);
    }

    private static final List<LaborLine> LABOR = List.of(
            new LaborLine(LaborConcept.CARPENTRY, "Mano de obra de carpintería", bd("6000"), null, null),
            new LaborLine(LaborConcept.UPHOLSTERY, "Mano de obra de tapicería", bd("3500"), null, null));

    private static OptionChoice fabric(long materialId, String name, String price) {
        return new OptionChoice(10L, OptionKind.FABRIC, "Tela", OptionPricing.CONSUMPTION, true,
                new MaterialLine(materialId, name, "Tela", "ML", "ML", bd("10"), Scaling.LINEAR, bd(price), true, null));
    }

    private static final OptionChoice STANDARD = fabric(100L, "Dove", "500");
    private static final OptionChoice PREMIUM = fabric(101L, "Bouclé", "1000");

    private PricingResult calc(ProductData p, List<MaterialLine> mats, List<CostItemLine> items, List<OptionChoice> opts, List<OptionChoice> defaults) {
        return engine.calculate(new PricingInput(p, mats, items, null, MarkupStrategy.MARKUP_ON_COST, bd("50"), false, bd("16"), 1,
                null, null, null, null, LABOR, opts, defaults, null, null));
    }

    @Test
    void manualCostWithBudgetLaborAndFabricDoesNotDoubleCountIncludedMaterial() {
        ProductData p = product(CostMethod.MANUAL, PriceMethod.AUTOMATIC, null, PricingMode.COST_PLUS, null, BigDecimal.ZERO, ChargeMode.IN_COST);
        // Herrería incluida en el presupuesto del herrero: no se suma otra vez.
        MaterialLine included = new MaterialLine(200L, "Herrería base", "Herrería", "PZA", "PZA", bd("1"), Scaling.FIXED, bd("2500"), true, null,
                CostBasis.PER_UNIT, null, MaterialCostMode.INCLUDED, "Presupuesto herrero", null);
        CostItemLine budget = new CostItemLine(1L, "Presupuesto herrero", CostItemType.SUPPLIER_BUDGET, 5L, "Herrería López", bd("4000"), BigDecimal.ONE, ItemScaling.LINEAR);
        PricingResult r = calc(p, List.of(included), List.of(budget), List.of(STANDARD), null);
        assertThat(r.valid()).isTrue();
        // 9,500 mano de obra + 4,000 presupuesto + 5,000 tela; la herrería incluida no se suma.
        assertThat(r.totalCost()).isEqualByComparingTo("18500");
        assertThat(r.laborCost()).isEqualByComparingTo("9500");
        assertThat(r.costItemsCost()).isEqualByComparingTo("4000");
        assertThat(r.optionsCost()).isEqualByComparingTo("5000");
        assertThat(r.materialsCost()).isEqualByComparingTo("0");
        assertThat(r.unitPrice()).isEqualByComparingTo("27750");
    }

    @Test
    void manualSalePriceIsNotChangedByFabricButCostIsTracked() {
        ProductData p = product(CostMethod.AUTOMATIC, PriceMethod.MANUAL, bd("30000"), PricingMode.COST_PLUS, null, BigDecimal.ZERO, ChargeMode.IN_COST);
        PricingResult std = calc(p, List.of(), List.of(), List.of(STANDARD), null);
        PricingResult prem = calc(p, List.of(), List.of(), List.of(PREMIUM), null);
        assertThat(std.unitPrice()).isEqualByComparingTo("30000");
        assertThat(prem.unitPrice()).isEqualByComparingTo("30000");
        assertThat(std.priceSource()).isEqualTo(PriceSource.MANUAL);
        assertThat(prem.totalCost().subtract(std.totalCost())).isEqualByComparingTo("5000");
        assertThat(prem.estimatedProfit()).isEqualByComparingTo("10500");
    }

    @Test
    void basePlusOptionsWithCombinedLogisticsCountsLogisticsOnce() {
        ProductData p = product(CostMethod.AUTOMATIC, PriceMethod.AUTOMATIC, null, PricingMode.BASE_PLUS_OPTIONS, bd("25000"),
                bd("1200"), ChargeMode.IN_COST);
        PricingResult std = calc(p, List.of(), List.of(), List.of(STANDARD), List.of(STANDARD));
        PricingResult prem = calc(p, List.of(), List.of(), List.of(PREMIUM), List.of(STANDARD));
        assertThat(std.unitPrice()).isEqualByComparingTo("25000");
        // Diferencia de costo 5,000 × 1.5 = 7,500; el flete+emplaye está en ambos y no altera el ajuste.
        assertThat(prem.unitPrice()).isEqualByComparingTo("32500");
        assertThat(prem.personalizationAdjustment()).isEqualByComparingTo("7500");
        assertThat(prem.totalCost()).isEqualByComparingTo("20700"); // 9,500 + 10,000 + 1,200
        assertThat(prem.steps().stream().filter(s -> s.label().startsWith("Flete y emplaye")).count()).isEqualTo(1);
    }

    @Test
    void mixedMethodSumsBudgetsAutomaticMaterialsLaborAndOption() {
        ProductData p = product(CostMethod.MIXED, PriceMethod.AUTOMATIC, null, PricingMode.COST_PLUS, null, BigDecimal.ZERO, ChargeMode.IN_COST);
        MaterialLine foam = new MaterialLine(300L, "Hule espuma", "Hule", "PZA", "PZA", bd("2"), Scaling.FIXED, bd("400"), true, null);
        CostItemLine budget = new CostItemLine(2L, "Barniz", CostItemType.SERVICE, null, null, bd("700"), BigDecimal.ONE, ItemScaling.FIXED);
        PricingResult r = calc(p, List.of(foam), List.of(budget), List.of(PREMIUM), null);
        assertThat(r.totalCost()).isEqualByComparingTo("21000"); // 9,500 + 800 + 700 + 10,000
    }

    @Test
    void fixedPriceModeBehavesLikeManualPriceAndPendingLaborOnlyWarns() {
        ProductData p = product(CostMethod.AUTOMATIC, PriceMethod.AUTOMATIC, null, PricingMode.FIXED_PRICE, bd("30000"), BigDecimal.ZERO, ChargeMode.IN_COST);
        PricingResult r = engine.calculate(new PricingInput(p, List.of(), List.of(), null, MarkupStrategy.MARKUP_ON_COST, bd("50"), false,
                bd("16"), 1, null, null, null, null,
                List.of(new LaborLine(LaborConcept.CARPENTRY, "Mano de obra de carpintería", null, null, null)), List.of(PREMIUM), null, null, null));
        assertThat(r.valid()).isTrue();
        assertThat(r.unitPrice()).isEqualByComparingTo("30000");
        assertThat(r.costKnown()).isFalse();
        assertThat(r.warnings()).anyMatch(w -> "LABOR_PENDING".equals(w.code()));
    }

    @Test
    void automaticPriceWithPendingLaborBlocks() {
        ProductData p = product(CostMethod.AUTOMATIC, PriceMethod.AUTOMATIC, null, PricingMode.COST_PLUS, null, BigDecimal.ZERO, ChargeMode.IN_COST);
        PricingResult r = engine.calculate(new PricingInput(p, List.of(), List.of(), null, MarkupStrategy.MARKUP_ON_COST, bd("50"), false,
                bd("16"), 1, null, null, null, null,
                List.of(new LaborLine(LaborConcept.UPHOLSTERY, "Mano de obra de tapicería", null, null, null)), List.of(STANDARD), null, null, null));
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).anyMatch(e -> "LABOR_PENDING".equals(e.code()));
    }
}
