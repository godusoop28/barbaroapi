package com.barbaro.api.flows;

import com.barbaro.api.common.ApiException;
import com.barbaro.api.documents.DocumentPdfService;
import com.barbaro.api.materials.MaterialService;
import com.barbaro.api.materials.MaterialTypeRepository;
import com.barbaro.api.orders.OrderService;
import com.barbaro.api.pricing.PricingDtos;
import com.barbaro.api.pricing.PricingModel;
import com.barbaro.api.pricing.PricingService;
import com.barbaro.api.products.Product;
import com.barbaro.api.products.ProductDtos;
import com.barbaro.api.products.ProductService;
import com.barbaro.api.quotations.QuotationDtos;
import com.barbaro.api.quotations.QuotationService;
import com.barbaro.api.categories.CategoryRepository;
import com.barbaro.api.suppliers.SupplierService;
import com.barbaro.api.support.IntegrationTest;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static com.barbaro.api.pricing.PricingModel.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Presupuestos de proveedores, métodos de costo/precio y su paso por cotización, pedido y PDF. */
class CostMethodsIntegrationTest extends IntegrationTest {
    @Autowired ProductService products;
    @Autowired SupplierService suppliers;
    @Autowired MaterialService materials;
    @Autowired MaterialTypeRepository types;
    @Autowired CategoryRepository categories;
    @Autowired QuotationService quotations;
    @Autowired OrderService orders;
    @Autowired PricingService pricing;
    @Autowired DocumentPdfService pdf;
    @Autowired JdbcTemplate jdbc;

    private Long miguel, felix, abraham, fabric, dove, rosa;

    private static BigDecimal bd(String v) {
        return v == null ? null : new BigDecimal(v);
    }

    private void setup() {
        data.asAdmin();
        miguel = supplier("Miguel");
        felix = supplier("Félix");
        abraham = supplier("Abraham");
        Long tStd = types.findByNameIgnoreCase("Tela estándar").orElseThrow().getId();
        Long tPrem = types.findByNameIgnoreCase("Tela premium").orElseThrow().getId();
        Long tWood = types.findByNameIgnoreCase("Madera").orElseThrow().getId();
        fabric = materials.create(new MaterialService.MaterialRequest("Tela base de referencia", tStd, "ML", bd("500"), null, null, true, null)).id();
        dove = materials.create(new MaterialService.MaterialRequest("Dove prueba", tPrem, "ML", bd("600"), null, null, true, null)).id();
        rosa = materials.create(new MaterialService.MaterialRequest("Rosa morada prueba", tWood, "PZA", null, null, null, true, null)).id();
    }

    private Long supplier(String name) {
        return suppliers.create(new SupplierService.SupplierRequest(name, null, null, null, null, null, null, null, null, null, null)).id();
    }

    private static ProductDtos.CostItemRequest item(Long supplier, String concept, String amount, ItemScaling scaling) {
        return new ProductDtos.CostItemRequest(null, concept, supplier, null, null, bd(amount), null, scaling, null, null, null, null);
    }

    private ProductDtos.ProductRequest request(String code, String category, String length, CostMethod cost, PriceMethod price, String manual,
                                               String packaging, String freight, String logistics, List<ProductDtos.MaterialItem> mats,
                                               List<ProductDtos.CostItemRequest> items, Long version) {
        Long cat = categories.findByCode(category).orElseThrow().getId();
        return new ProductDtos.ProductRequest(code, cat, true, 6, null, Product.TimeUnit.WEEKS, null, "m", bd(length), bd("1"), bd("0.83"), null,
                null, null, null, bd(packaging), "IN_COST", bd(freight), "IN_COST", true, Dimension.LENGTH, AdjustmentMethod.BY_COMPONENTS,
                ReferenceSource.MATERIALS, null, null, null, mats, version, cost, price, bd(manual), null, bd(logistics), "IN_COST", items);
    }

    /** Sofá 001 de tres plazas (Excel, hoja Sofás, filas 11 a 16). */
    private ProductDtos.ProductDetail sofa() {
        return products.create(request("SOF-901-3P", "SOF", "3", CostMethod.MIXED, PriceMethod.MANUAL, "34200", "500", "0", "0",
                List.of(new ProductDtos.MaterialItem(fabric, bd("12"), Scaling.LINEAR)),
                List.of(item(miguel, null, "15000", ItemScaling.LINEAR), item(felix, null, "1200", ItemScaling.FIXED)), null));
    }

    @Test
    void mixedProductWithSupplierBudgetsAndManualPrice() {
        setup();
        var p = sofa();
        assertThat(p.costMethod()).isEqualTo(CostMethod.MIXED);
        assertThat(p.priceMethod()).isEqualTo(PriceMethod.MANUAL);
        assertThat(p.costItems()).hasSize(2);
        assertThat(p.costItems().get(0).concept()).isEqualTo("Presupuesto de proveedor");   // no se inventan especialidades
        assertThat(p.costItems().get(0).supplierName()).isEqualTo("Miguel");
        assertThat(p.pricing().totalCost()).isEqualByComparingTo("22700");
        assertThat(p.pricing().suggestedPrice()).isEqualByComparingTo("34050");
        assertThat(p.pricing().unitPrice()).isEqualByComparingTo("34200");
        assertThat(p.pricing().estimatedProfit()).isEqualByComparingTo("11500");

        // El proveedor muestra los productos con sus presupuestos (importe por producto, no tarifa global)
        var costs = suppliers.productCosts(miguel);
        assertThat(costs).hasSize(1);
        assertThat(costs.get(0).baseCode()).isEqualTo("SOF-901-3P");
        assertThat(costs.get(0).total()).isEqualByComparingTo("15000");
        // Registrar un presupuesto no genera movimientos financieros
        assertThat(jdbc.queryForObject("select count(*) from supplier_payments", Integer.class)).isZero();

        // Filtros del listado
        assertThat(products.list(null, null, null, null, null, CostMethod.MIXED, null, 0, 50, null).content())
                .extracting(ProductDtos.ProductListItem::baseCode).containsExactly("SOF-901-3P");
        assertThat(products.list(null, null, null, null, miguel, null, null, 0, 50, null).content()).hasSize(1);
    }

    @Test
    void fabricPriceChangeKeepsManualPriceAndHistoricQuotation() {
        setup();
        var p = sofa();
        var q = data.draft(List.of(new QuotationDtos.ItemRequest(null, p.id(), 1, null, null, null, null)));
        assertThat(q.items().get(0).unitPrice()).isEqualByComparingTo("34200");
        assertThat(q.items().get(0).unitCost()).isEqualByComparingTo("22700");

        var m = materials.get(fabric);
        materials.update(fabric, new MaterialService.MaterialRequest(m.name(), m.materialTypeId(), "ML", bd("550"), null, null, true, m.version()));
        var after = products.get(p.id());
        assertThat(after.pricing().unitPrice()).isEqualByComparingTo("34200");         // manual: no cambia
        assertThat(after.pricing().totalCost()).isEqualByComparingTo("23300");
        assertThat(after.pricing().estimatedProfit()).isEqualByComparingTo("10900");
        assertThat(quotations.get(q.id()).items().get(0).unitCost()).isEqualByComparingTo("22700");   // histórico
    }

    @Test
    void quotationLineCustomization_fabricMeasuresAndPrice_staysInTheLine() throws Exception {
        setup();
        var p = sofa();
        var overrides = new PricingDtos.LineOverrides(List.of(new PricingDtos.MaterialOverride(fabric, dove, null)), null,
                CustomPriceMode.RECALCULATE, null);
        var line = new QuotationDtos.ItemRequest(null, p.id(), 1, null, null,
                new PricingDtos.CustomDimensionsRequest("m", bd("2.70"), null, null, null), null, overrides);
        var q = data.draft(List.of(line));
        var it = q.items().get(0);
        // Miguel 13,500 (estimado) + Dove 10.8 × 600 = 6,480 + Félix 1,200 + emplaye 500 = 21,680 → × 1.5 = 32,520
        assertThat(it.unitCost()).isEqualByComparingTo("21680");
        assertThat(it.unitPrice()).isEqualByComparingTo("32520");
        assertThat(it.priceSource()).isEqualTo("CUSTOM_RECALCULATED");
        assertThat(it.materialsText()).contains("Dove prueba").doesNotContain("Tela base de referencia");
        assertThat(it.overrides().materials()).hasSize(1);

        // El producto no cambia
        var product = products.get(p.id());
        assertThat(product.materials()).extracting(ProductDtos.ProductMaterialDto::name).containsExactly("Tela base de referencia");
        assertThat(product.pricing().unitPrice()).isEqualByComparingTo("34200");

        // Guardar de nuevo sin cambios conserva el precio; actualizar precios reutiliza la personalización
        var same = new QuotationDtos.ItemRequest(it.id(), p.id(), 1, null, null,
                new PricingDtos.CustomDimensionsRequest("m", bd("2.70"), null, null, null), null, overrides);
        q = quotations.update(q.id(), new QuotationDtos.QuotationRequest(data.customerId, null, null, null, true, null, null, null, List.of(same), q.version()));
        assertThat(q.items().get(0).unitPrice()).isEqualByComparingTo("32520");
        var refreshed = quotations.refreshPrices(q.id());
        assertThat(refreshed.changes()).isEmpty();

        // El PDF no muestra proveedores, costos ni ganancia
        try (var doc = Loader.loadPDF(pdf.quotation(q.id(), null).content())) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("SOF-901-3P");
            assertThat(text).doesNotContain("Miguel").doesNotContain("Félix").doesNotContain("21,680").doesNotContain("13,500")
                    .doesNotContainIgnoringCase("costo").doesNotContainIgnoringCase("ganancia");
        }
        // El pedido conserva los valores acordados
        var res = quotations.convertToOrder(q.id());
        var order = orders.get(res.orderId());
        assertThat(order.items().get(0).unitPrice()).isEqualByComparingTo("32520");
    }

    @Test
    void manualPriceProportionalAndSpecialPriceInQuotation() {
        setup();
        var p = sofa();
        var custom = new PricingDtos.CustomDimensionsRequest("m", bd("2.70"), null, null, null);
        var prop = pricing.calculate(new PricingDtos.CalculateRequest(p.id(), 1, null, null, false, custom,
                new PricingDtos.LineOverrides(null, null, CustomPriceMode.PROPORTIONAL, null)));
        assertThat(prop.unitPrice()).isEqualByComparingTo("30780");
        var special = pricing.calculate(new PricingDtos.CalculateRequest(p.id(), 1, null, null, false, null,
                new PricingDtos.LineOverrides(null, null, CustomPriceMode.SPECIAL, bd("33000"))));
        assertThat(special.unitPrice()).isEqualByComparingTo("33000");
        assertThat(special.priceSource()).isEqualTo(PriceSource.SPECIAL);
        // Importe de un presupuesto capturado sólo para la partida
        Long miguelItem = products.get(p.id()).costItems().get(0).id();
        var adjusted = pricing.calculate(new PricingDtos.CalculateRequest(p.id(), 1, null, null, false, null,
                new PricingDtos.LineOverrides(null, List.of(new PricingDtos.CostItemOverride(miguelItem, bd("14000"))), null, null)));
        assertThat(adjusted.cost().totalCost()).isEqualByComparingTo("21700");
        assertThat(products.get(p.id()).costItems().get(0).amount()).isEqualByComparingTo("15000");
    }

    @Test
    void manualCostWithIncludedMaterialAndCombinedLogistics() {
        setup();
        // Mesa de centro 002 (Excel): Gerardo $23,138 + flete y emplaye $1,200 → $24,338
        var mesa = products.create(request("MCE-902", "MCE", "1.85", CostMethod.MANUAL, PriceMethod.MANUAL, "36000", "0", "0", "1200",
                List.of(new ProductDtos.MaterialItem(rosa, null, Scaling.LINEAR, null, null, MaterialCostMode.INCLUDED, 0)),
                List.of(item(abraham, "Presupuesto de fabricación", "23138", ItemScaling.LINEAR)), null));
        assertThat(mesa.pricing().valid()).isTrue();
        assertThat(mesa.pricing().totalCost()).isEqualByComparingTo("24338");
        assertThat(mesa.pricing().logisticsCost()).isEqualByComparingTo("1200");
        assertThat(mesa.pricing().estimatedProfit()).isEqualByComparingTo("11662");
        var wood = mesa.materials().get(0);
        assertThat(wood.costMode()).isEqualTo(MaterialCostMode.INCLUDED);
        assertThat(wood.counted()).isFalse();
        assertThat(wood.includedInCostItemId()).isEqualTo(mesa.costItems().get(0).id());
    }

    @Test
    void knownPriceWithPendingCostIsQuotableWithoutProfit() {
        setup();
        var p = products.create(request("MLA-903", "MLA", "0.6", CostMethod.MANUAL, PriceMethod.MANUAL, "12000", "0", "0", "0",
                List.of(), List.of(item(abraham, null, null, ItemScaling.LINEAR)), null));
        assertThat(p.pricing().valid()).isTrue();
        assertThat(p.pricing().costKnown()).isFalse();
        assertThat(p.pricing().estimatedProfit()).isNull();
        assertThat(products.list(null, null, null, null, null, null, "COST_PENDING", 0, 50, null).content())
                .extracting(ProductDtos.ProductListItem::baseCode).containsExactly("MLA-903");
        var q = data.draft(List.of(new QuotationDtos.ItemRequest(null, p.id(), 1, null, null, null, null)));
        assertThat(q.items().get(0).unitPrice()).isEqualByComparingTo("12000");
        assertThat(q.items().get(0).costKnown()).isFalse();
        assertThat(q.estimatedProfit()).isNull();             // la ganancia no es el precio total
    }

    @Test
    void oldStyleUpdateKeepsMethodsAndBudgets() {
        setup();
        var p = sofa();
        var u = products.update(p.id(), new ProductDtos.ProductRequest(p.baseCode(), p.categoryId(), true, 6, null, Product.TimeUnit.WEEKS,
                "nota", "m", bd("3"), bd("1"), bd("0.83"), null, null, null, null, bd("500"), "IN_COST", bd("0"), "IN_COST", true,
                Dimension.LENGTH, AdjustmentMethod.BY_COMPONENTS, ReferenceSource.MATERIALS, null, null, null,
                List.of(new ProductDtos.MaterialItem(fabric, bd("12"), Scaling.LINEAR)), p.version()));
        assertThat(u.costMethod()).isEqualTo(CostMethod.MIXED);
        assertThat(u.priceMethod()).isEqualTo(PriceMethod.MANUAL);
        assertThat(u.manualPrice()).isEqualByComparingTo("34200");
        assertThat(u.costItems()).hasSize(2);
        assertThat(u.pricing().totalCost()).isEqualByComparingTo("22700");
    }

    @Test
    void duplicateCopiesBudgetsAndMethods() {
        setup();
        var p = sofa();
        var copy = products.duplicate(p.id(), new ProductDtos.DuplicateRequest("SOF-901-2P"));
        assertThat(copy.costItems()).hasSize(2);
        assertThat(copy.costMethod()).isEqualTo(CostMethod.MIXED);
        assertThat(copy.pricing().totalCost()).isEqualByComparingTo("22700");
    }

    @Test
    void salesUsersDoNotSeeBudgetsNorChangeCosts() {
        setup();
        var p = sofa();
        data.as(data.ventasId);
        var seen = products.get(p.id());
        assertThat(seen.costItems()).isEmpty();
        assertThat(seen.pricing().totalCost()).isNull();
        assertThat(seen.pricing().suggestedPrice()).isNull();
        assertThat(seen.pricing().estimatedProfit()).isNull();
        assertThat(seen.pricing().unitPrice()).isEqualByComparingTo("34200");
        assertThat(seen.manualPrice()).isEqualByComparingTo("34200");
        assertThat(suppliers.productCosts(miguel)).isNotNull(); // el controlador exige COSTS_VIEW; aquí sólo se valida el servicio
        Long miguelItem = jdbc.queryForObject("select id from product_cost_items where product_id = ? order by sort_order limit 1", Long.class, p.id());
        assertThatThrownBy(() -> pricing.calculate(new PricingDtos.CalculateRequest(p.id(), 1, null, null, false, null,
                new PricingDtos.LineOverrides(null, List.of(new PricingDtos.CostItemOverride(miguelItem, bd("1"))), null, null))))
                .isInstanceOf(ApiException.class);
        var calc = pricing.calculate(new PricingDtos.CalculateRequest(p.id(), 1, null, null, false, null));
        assertThat(calc.cost()).isNull();
        assertThat(calc.costItems()).isEmpty();
        assertThat(calc.steps()).noneMatch(s -> "COST".equals(s.kind()));
    }

    @Test
    void migrationKeepsExistingProductsOnTheirCurrentCalculation() {
        // Los productos de TestData (anteriores a V13) siguen en método automático y con el mismo precio
        data.asAdmin();
        var p = products.get(data.productId);
        assertThat(p.costMethod()).isEqualTo(CostMethod.AUTOMATIC);
        assertThat(p.priceMethod()).isEqualTo(PriceMethod.AUTOMATIC);
        assertThat(p.pricing().unitPrice()).isEqualByComparingTo("38475.00");
    }
}
