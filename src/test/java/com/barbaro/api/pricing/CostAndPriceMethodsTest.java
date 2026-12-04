package com.barbaro.api.pricing;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static com.barbaro.api.pricing.PricingModel.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Métodos de costo (automático, manual, mixto) y de precio (automático, manual), independientes.
 * Los casos «Excel» reproducen ejemplos reales de «Precios Barbaro Files - 2026 (1).xlsx».
 */
class CostAndPriceMethodsTest {
    private final PricingEngine engine = new PricingEngine();

    private static BigDecimal bd(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    /** Producto de prueba configurable. */
    private static final class P {
        CostMethod cost = CostMethod.MIXED;
        PriceMethod price = PriceMethod.MANUAL;
        String manual;
        String packaging = "0", freight = "0", logistics = "0";
        ChargeMode packagingMode = ChargeMode.IN_COST, freightMode = ChargeMode.IN_COST, logisticsMode = ChargeMode.IN_COST;
        MarkupStrategy strategy;
        String pct;
        String length = "3";
        CustomConfig custom;
        final List<MaterialLine> materials = new ArrayList<>();
        final List<CostItemLine> items = new ArrayList<>();
        long nextId = 1;

        P item(String concept, String amount, ItemScaling scaling) {
            items.add(new CostItemLine(nextId++, concept, CostItemType.SUPPLIER_BUDGET, null, concept, bd(amount), BigDecimal.ONE, scaling));
            return this;
        }

        P item(String concept, String amount) {
            return item(concept, amount, ItemScaling.LINEAR);
        }

        P fabric(String meters, String price, Scaling scaling) {
            materials.add(new MaterialLine(100 + nextId++, "Tela base de referencia", "Tela estándar", "ML", "ML", bd(meters), scaling, bd(price),
                    true, null, CostBasis.PER_UNIT, null, MaterialCostMode.AUTOMATIC, null, null));
            return this;
        }

        P fabric(String meters, String price) {
            return fabric(meters, price, Scaling.LINEAR);
        }

        P material(String name, MaterialCostMode mode, String price, String qty, String manualAmount, String includedIn) {
            materials.add(new MaterialLine(100 + nextId++, name, "Madera", "PZA", "PZA", bd(qty), Scaling.LINEAR, bd(price), true, null,
                    mode == MaterialCostMode.MANUAL ? CostBasis.PER_PRODUCT : CostBasis.PER_UNIT, bd(manualAmount), mode, includedIn, null));
            return this;
        }

        ProductData data() {
            return new ProductData(1L, "TEST-001", strategy, bd(pct), bd(packaging), packagingMode, bd(freight), freightMode, bd(logistics), logisticsMode,
                    "m", new Dims(bd(length), bd("1"), bd("0.83"), null), custom, cost, price, bd(manual));
        }
    }

    private PricingResult run(P p) {
        return run(p, null, null, null, false, 1);
    }

    private PricingResult run(P p, CustomRequest custom, CustomPriceMode mode, String special, boolean tax, int qty) {
        return engine.calculate(new PricingInput(p.data(), p.materials, p.items, custom, MarkupStrategy.MARKUP_ON_COST, bd("50"), tax, bd("16"),
                qty, null, null, mode, bd(special)));
    }

    private static void money(BigDecimal actual, String expected) {
        assertThat(actual).isEqualByComparingTo(expected);
    }

    // =================================================================== aceptación: ejemplos reales del Excel

    @Nested
    class ExcelAcceptance {

        @Test
        void caseA_sofa001TwoSeats_mixedWithManualPrice() {
            P p = new P();
            p.length = "2.5";
            p.item("Miguel", "11500").fabric("10", "500").item("Félix", "1200", ItemScaling.FIXED);
            p.packaging = "500";
            p.manual = "29300";
            var r = run(p);
            assertThat(r.valid()).isTrue();
            assertThat(r.costKnown()).isTrue();
            money(r.manufacturingCost(), "17700");
            money(r.totalCost(), "18200");
            money(r.suggestedPrice(), "27300");
            money(r.unitPrice(), "29300");
            assertThat(r.priceSource()).isEqualTo(PriceSource.MANUAL);
            money(r.estimatedProfit(), "11100");
            money(r.estimatedMarkupPercent(), "60.99");
            money(r.estimatedMarginPercent(), "37.88");
        }

        @Test
        void caseB_sofa001ThreeSeats_withAndWithoutVat() {
            P p = sofa3p();
            var r = run(p);
            money(r.totalCost(), "22700");
            money(r.suggestedPrice(), "34050");
            money(r.unitPrice(), "34200");
            money(r.estimatedProfit(), "11500");

            var withTax = run(p, null, null, null, true, 1);
            money(withTax.netAmount(), "34200");
            money(withTax.taxAmount(), "5472");
            money(withTax.total(), "39672");
            var noTax = run(p, null, null, null, false, 1);
            money(noTax.total(), "34200");
        }

        @Test
        void caseC_banca001_threeSuppliersFabricFreightAndPackaging() {
            P p = new P();
            p.length = "1.8";
            p.item("Abraham", "14720").item("Miguel", "4500").item("Julio", "1000").fabric("4.5", "500");
            p.freight = "800";
            p.packaging = "300";
            p.manual = "29600";
            var r = run(p);
            money(r.totalCost(), "23570");
            money(r.suggestedPrice(), "35355");
            money(r.unitPrice(), "29600");
            money(r.estimatedProfit(), "6030");
            assertThat(r.warnings()).extracting(Issue::code).contains("BELOW_SUGGESTED");
        }

        @Test
        void caseD_mesaCentro001_manualCostWithIncludedWood() {
            P p = new P();
            p.cost = CostMethod.MANUAL;
            p.item("Abraham", "17850");
            p.material("Rosa morada", MaterialCostMode.INCLUDED, null, null, null, "Abraham");
            p.freight = "2000";
            p.packaging = "200";
            p.manual = "29800";
            var r = run(p);
            assertThat(r.valid()).isTrue();
            assertThat(r.errors()).isEmpty();
            money(r.manufacturingCost(), "17850");          // la madera no se suma otra vez
            money(r.totalCost(), "20050");
            money(r.suggestedPrice(), "30075");
            money(r.unitPrice(), "29800");                  // no se sustituye por el sugerido
            money(r.estimatedProfit(), "9750");
            assertThat(r.materials().get(0).counted()).isFalse();
            assertThat(r.materials().get(0).ruleDescription()).contains("Incluido en «Abraham»");
        }

        @Test
        void caseE_mesaCentro002_combinedFreightAndPackagingIsNotSplit() {
            P p = new P();
            p.cost = CostMethod.MANUAL;
            p.item("Gerardo", "23138");
            p.logistics = "1200";
            p.manual = "36000";
            var r = run(p);
            money(r.logisticsCost(), "1200");
            money(r.packagingCost(), "0");
            money(r.freightCost(), "0");
            money(r.totalCost(), "24338");
            money(r.suggestedPrice(), "36507");
            money(r.estimatedProfit(), "11662");
            assertThat(r.steps()).anyMatch(s -> s.label().startsWith("Flete y embalaje") && s.amount().compareTo(bd("1200")) == 0);
        }

        @Test
        void caseF_silla001_supplierFabricAndManualInoxConcept() {
            P p = new P();
            p.length = "0.5";
            p.item("Miguel", "2000").fabric("1.5", "500");
            p.items.add(new CostItemLine(99L, "Inox", CostItemType.MATERIAL, null, null, bd("3000"), BigDecimal.ONE, ItemScaling.FIXED));
            p.freight = "400";
            p.packaging = "200";
            p.manual = "10500";
            var r = run(p);
            money(r.totalCost(), "6350");
            money(r.suggestedPrice(), "9525");
            money(r.estimatedProfit(), "4150");
        }

        @Test
        void caseG_comedor001_multipleSuppliers() {
            P p = new P();
            p.cost = CostMethod.MANUAL;
            p.item("Rogelio", "8500").item("Marmoles Verona", "8000").item("Luis", "2900");
            p.freight = "1200";
            p.packaging = "500";
            p.manual = "31600";
            var r = run(p);
            assertThat(r.costItems()).hasSize(3);
            money(r.costItemsCost(), "19400");
            money(r.totalCost(), "21100");
            money(r.suggestedPrice(), "31650");
            money(r.estimatedProfit(), "10500");
        }

        @Test
        void caseH_escritorio001_automaticPriceWith30PercentMarkup() {
            P p = new P();
            p.cost = CostMethod.MANUAL;
            p.price = PriceMethod.AUTOMATIC;
            p.strategy = MarkupStrategy.MARKUP_ON_COST;
            p.pct = "30";
            p.item("Pedro", "12600").item("Julio", "3000");
            p.items.add(new CostItemLine(98L, "Material Laca", CostItemType.MATERIAL, null, null, bd("350"), BigDecimal.ONE, ItemScaling.FIXED));
            p.freight = "1200";
            p.packaging = "300";
            var r = run(p);
            money(r.totalCost(), "17450");
            money(r.unitPrice(), "22685");
            assertThat(r.priceSource()).isEqualTo(PriceSource.SUGGESTED);
            money(r.estimatedProfit(), "5235");
        }
    }

    private static P sofa3p() {
        P p = new P();
        p.item("Miguel", "15000").fabric("12", "500").item("Félix", "1200", ItemScaling.FIXED);
        p.packaging = "500";
        p.manual = "34200";
        return p;
    }

    // =================================================================== regla de tres

    @Test
    void ruleOfThreeByComponents_scalesProportionalItemsKeepsFixedOnes() {
        P p = sofa3p();
        p.price = PriceMethod.AUTOMATIC;
        p.custom = new CustomConfig(true, Dimension.LENGTH, AdjustmentMethod.BY_COMPONENTS, ReferenceSource.MATERIALS, null, null, null);
        var r = run(p, new CustomRequest("m", bd("2.70"), null, null, null), null, null, false, 1);
        assertThat(r.valid()).isTrue();
        money(r.custom().factor(), "0.9");
        var miguel = r.costItems().stream().filter(i -> i.concept().equals("Miguel")).findFirst().orElseThrow();
        money(miguel.amount(), "13500");
        assertThat(miguel.estimated()).isTrue();
        assertThat(r.costItems().stream().filter(i -> i.concept().equals("Félix")).findFirst().orElseThrow().amount()).isEqualByComparingTo("1200");
        money(r.materials().get(0).quantity(), "10.8");
        money(r.materials().get(0).amount(), "5400");
        money(r.totalCost(), "20600");                     // 13,500 + 5,400 + 1,200 + 500 (sin volver a aplicar el factor)
        money(r.unitPrice(), "30900");
        assertThat(r.priceSource()).isEqualTo(PriceSource.CUSTOM_RECALCULATED);
    }

    @Test
    void ruleOfThreeProportional_onManualBudget() {
        P p = new P();
        p.cost = CostMethod.MANUAL;
        p.price = PriceMethod.AUTOMATIC;
        p.item("Miguel", "15000");
        p.custom = new CustomConfig(true, Dimension.LENGTH, AdjustmentMethod.PROPORTIONAL, ReferenceSource.MATERIALS, null, null, null);
        var r = run(p, new CustomRequest("m", bd("2.70"), null, null, null), null, null, false, 1);
        money(r.custom().adjustedCost(), "13500");
    }

    @Test
    void manualScalingItemRequiresANewAmountForCustomMeasures() {
        P p = sofa3p();
        p.items.set(0, new CostItemLine(1L, "Miguel", CostItemType.SUPPLIER_BUDGET, null, "Miguel", bd("15000"), BigDecimal.ONE, ItemScaling.MANUAL));
        p.custom = new CustomConfig(true, Dimension.LENGTH, AdjustmentMethod.BY_COMPONENTS, ReferenceSource.MATERIALS, null, null, null);
        var r = run(p, new CustomRequest("m", bd("2.70"), null, null, null), CustomPriceMode.RECALCULATE, null, false, 1);
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).extracting(Issue::code).contains("MANUAL_ITEM_NEEDS_AMOUNT");

        p.items.set(0, new CostItemLine(1L, "Miguel", CostItemType.SUPPLIER_BUDGET, null, "Miguel", bd("15000"), BigDecimal.ONE, ItemScaling.MANUAL, bd("14000")));
        var ok = run(p, new CustomRequest("m", bd("2.70"), null, null, null), CustomPriceMode.RECALCULATE, null, false, 1);
        assertThat(ok.valid()).isTrue();
        money(ok.costItems().get(0).amount(), "14000");
        assertThat(ok.costItems().get(0).overridden()).isTrue();
        money(ok.totalCost(), "21100");                    // 14,000 + 5,400 + 1,200 + 500
    }

    @Test
    void manualPriceWithCustomMeasures_proportionalRecalculatedOrSpecial() {
        P p = sofa3p();
        p.custom = new CustomConfig(true, Dimension.LENGTH, AdjustmentMethod.BY_COMPONENTS, ReferenceSource.MATERIALS, null, null, null);
        CustomRequest req = new CustomRequest("m", bd("2.70"), null, null, null);
        var proportional = run(p, req, CustomPriceMode.PROPORTIONAL, null, false, 1);
        money(proportional.unitPrice(), "30780");          // 34,200 × 0.9
        assertThat(proportional.priceSource()).isEqualTo(PriceSource.CUSTOM_PROPORTIONAL);
        var recalculated = run(p, req, CustomPriceMode.RECALCULATE, null, false, 1);
        money(recalculated.unitPrice(), "30900");
        var special = run(p, req, CustomPriceMode.SPECIAL, "31000", false, 1);
        money(special.unitPrice(), "31000");
        assertThat(special.priceSource()).isEqualTo(PriceSource.SPECIAL);
        var missingSpecial = run(p, req, CustomPriceMode.SPECIAL, null, false, 1);
        assertThat(missingSpecial.errors()).extracting(Issue::code).contains("SPECIAL_PRICE_REQUIRED");
    }

    // =================================================================== precio de venta

    @Test
    void automaticPrice_markupOnCostVsMarginOnSale() {
        P p = new P();
        p.cost = CostMethod.MANUAL;
        p.price = PriceMethod.AUTOMATIC;
        p.item("Abraham", "10000");
        p.strategy = MarkupStrategy.MARKUP_ON_COST;
        p.pct = "50";
        money(run(p).unitPrice(), "15000");                // ×1.5 es incremento del 50% sobre costo
        p.strategy = MarkupStrategy.MARGIN_ON_SALE;
        money(run(p).unitPrice(), "20000");                // margen 50% sobre venta = costo / 0.5
        p.strategy = MarkupStrategy.MARKUP_ON_COST;
        p.pct = "30";
        money(run(p).unitPrice(), "13000");
    }

    @Test
    void negativeProfitIsShownAndWarned() {
        P p = new P();
        p.cost = CostMethod.MANUAL;
        p.item("Abraham", "20000");
        p.manual = "18000";
        var r = run(p);
        assertThat(r.valid()).isTrue();
        money(r.estimatedProfit(), "-2000");
        assertThat(r.estimatedMarginPercent()).isNegative();
        assertThat(r.warnings()).extracting(Issue::code).contains("NEGATIVE_PROFIT");
    }

    @Test
    void knownPriceWithPendingCost_canBeQuotedButProfitIsUnknown() {
        P p = new P();
        p.cost = CostMethod.MANUAL;
        p.item("Abraham", null);                            // presupuesto pendiente
        p.manual = "29800";
        var r = run(p);
        assertThat(r.valid()).isTrue();
        assertThat(r.costKnown()).isFalse();
        money(r.unitPrice(), "29800");
        assertThat(r.estimatedProfit()).isNull();           // nunca precio total como ganancia
        assertThat(r.estimatedMarginPercent()).isNull();
        assertThat(r.suggestedPrice()).isNull();
        assertThat(r.warnings()).extracting(Issue::code).contains("COST_ITEM_PENDING", "COST_PENDING");
    }

    @Test
    void productWithoutCostsAndWithKnownPrice_isQuotableWithoutProfit() {
        P p = new P();
        p.cost = CostMethod.MANUAL;
        p.manual = "12000";
        var r = run(p);
        assertThat(r.valid()).isTrue();
        assertThat(r.costKnown()).isFalse();
        assertThat(r.warnings()).extracting(Issue::code).contains("NO_COST_ITEMS");
    }

    @Test
    void missingCostAndMissingPrice_blocksQuotation() {
        P p = new P();
        p.cost = CostMethod.MANUAL;
        var r = run(p);
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).extracting(Issue::code).contains("MISSING_MANUAL_PRICE");
        P auto = new P();
        auto.cost = CostMethod.MANUAL;
        auto.price = PriceMethod.AUTOMATIC;
        assertThat(run(auto).errors()).extracting(Issue::code).contains("NO_COST_ITEMS");
    }

    @Test
    void automaticPriceWithPendingCost_isBlocked() {
        P p = new P();
        p.price = PriceMethod.AUTOMATIC;
        p.item("Miguel", "15000").fabric("12", null);
        var r = run(p);
        assertThat(r.valid()).isFalse();
        assertThat(r.errors()).extracting(Issue::code).contains("MATERIAL_PENDING");
    }

    @Test
    void fabricPriceChange_recalculatesAutomaticPriceButKeepsManualPrice() {
        P manual = new P();
        manual.item("Miguel", "15000").fabric("12", "550").item("Félix", "1200", ItemScaling.FIXED);
        manual.packaging = "500";
        manual.manual = "34200";
        var m = run(manual);
        money(m.materialsCost(), "6600");                  // 12 × 550 (antes 6,000)
        money(m.totalCost(), "23300");
        money(m.unitPrice(), "34200");                     // el precio manual no cambia
        money(m.estimatedProfit(), "10900");               // sólo baja la ganancia
        money(m.suggestedPrice(), "34950");

        manual.price = PriceMethod.AUTOMATIC;
        money(run(manual).unitPrice(), "34950");            // automático: se recalcula
    }

    // =================================================================== participación de materiales

    @Test
    void informativeMaterialWithoutPriceDoesNotBlock() {
        P p = new P();
        p.cost = CostMethod.AUTOMATIC;
        p.price = PriceMethod.AUTOMATIC;
        p.fabric("8", "500");
        p.material("Nogal", MaterialCostMode.INFORMATIVE, null, null, null, null);
        var r = run(p);
        assertThat(r.valid()).isTrue();
        money(r.materialsCost(), "4000");
        assertThat(r.materials().get(1).counted()).isFalse();
        assertThat(r.materials().get(1).pending()).isFalse();
    }

    @Test
    void manualMaterialAmountIsProductSpecific() {
        P p = new P();
        p.cost = CostMethod.AUTOMATIC;
        p.price = PriceMethod.AUTOMATIC;
        p.material("Cubierta de mármol", MaterialCostMode.MANUAL, "999", null, "8000", null);
        p.fabric("2", "500");
        var r = run(p);
        money(r.materialsCost(), "9000");                  // 8,000 + 2 × 500 (el precio global 999 no interviene)
    }

    @Test
    void automaticMaterialsInManualMethodAreNotCounted() {
        P p = new P();
        p.cost = CostMethod.MANUAL;
        p.item("Abraham", "10000").fabric("4", "500");
        p.manual = "16000";
        var r = run(p);
        money(r.manufacturingCost(), "10000");
        assertThat(r.warnings()).extracting(Issue::code).contains("MATERIAL_NOT_COUNTED");
    }

    @Test
    void automaticMethodIgnoresBudgetsWithWarning() {
        P p = new P();
        p.cost = CostMethod.AUTOMATIC;
        p.price = PriceMethod.AUTOMATIC;
        p.fabric("4", "500").item("Abraham", "10000");
        var r = run(p);
        money(r.manufacturingCost(), "2000");
        assertThat(r.warnings()).extracting(Issue::code).contains("COST_ITEMS_IGNORED");
    }

    @Test
    void severalConceptsOfTheSameSupplierAreAllCounted() {
        P p = new P();
        p.cost = CostMethod.MANUAL;
        p.manual = "40000";
        p.items.add(new CostItemLine(1L, "Estructura", CostItemType.SUPPLIER_BUDGET, 7L, "Miguel", bd("15000"), BigDecimal.ONE, ItemScaling.LINEAR));
        p.items.add(new CostItemLine(2L, "Tapizado", CostItemType.SERVICE, 7L, "Miguel", bd("4500"), BigDecimal.ONE, ItemScaling.LINEAR));
        p.items.add(new CostItemLine(3L, "Patas", CostItemType.SUPPLIER_BUDGET, 8L, "Julio", bd("500"), bd("4"), ItemScaling.FIXED));
        var r = run(p);
        money(r.manufacturingCost(), "21500");             // 15,000 + 4,500 + 4 × 500
    }

    @Test
    void fabricSubstitutionReplacesCostInsteadOfAdding() {
        P p = sofa3p();
        p.materials.set(0, new MaterialLine(500L, "Dove", "Tela premium", "ML", "ML", bd("12"), Scaling.LINEAR, bd("600"), true, null,
                CostBasis.PER_UNIT, null, MaterialCostMode.AUTOMATIC, null, "Sustituye a «Tela base de referencia»"));
        var r = run(p);
        assertThat(r.materials()).hasSize(1);
        money(r.materialsCost(), "7200");
        money(r.totalCost(), "23900");                     // 15,000 + 7,200 + 1,200 + 500
    }

    @Test
    void freightAndPackagingModes_inCostAbsorbedAndSeparate() {
        P p = new P();
        p.cost = CostMethod.MANUAL;
        p.price = PriceMethod.AUTOMATIC;
        p.strategy = MarkupStrategy.MARKUP_ON_COST;
        p.pct = "50";
        p.item("Abraham", "10000");
        p.freight = "1000";
        p.freightMode = ChargeMode.SEPARATE_CHARGE;
        p.packaging = "200";
        p.packagingMode = ChargeMode.ABSORBED;
        p.logistics = "600";
        p.logisticsMode = ChargeMode.IN_COST;
        var r = run(p);
        money(r.costForPrice(), "10600");
        money(r.unitPrice(), "15900");
        money(r.totalCost(), "10800");
        money(r.separateFreight(), "1000");
    }
}
