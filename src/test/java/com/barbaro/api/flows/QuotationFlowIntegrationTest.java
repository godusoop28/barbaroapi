package com.barbaro.api.flows;

import com.barbaro.api.common.ApiException;
import com.barbaro.api.documents.DocumentPdfService;
import com.barbaro.api.documents.PdfOptions;
import com.barbaro.api.materials.MaterialService;
import com.barbaro.api.materials.MaterialTypeRepository;
import com.barbaro.api.orders.OrderService;
import com.barbaro.api.pricing.PricingDtos;
import com.barbaro.api.pricing.PricingModel;
import com.barbaro.api.pricing.PricingService;
import com.barbaro.api.products.ProductDtos;
import com.barbaro.api.products.ProductService;
import com.barbaro.api.quotations.QuotationDtos;
import com.barbaro.api.quotations.QuotationService;
import com.barbaro.api.support.IntegrationTest;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QuotationFlowIntegrationTest extends IntegrationTest {

    @Autowired QuotationService quotations;
    @Autowired DocumentPdfService pdf;
    @Autowired PricingService pricing;
    @Autowired MaterialService materials;
    @Autowired MaterialTypeRepository types;
    @Autowired ProductService products;
    @Autowired OrderService orders;

    @Test
    void illustrativeCaseThroughQuotation() {
        data.asAdmin();
        var q = data.draft(List.of(data.illustrativeItem(1, new BigDecimal("5"))));
        var it = q.items().get(0);
        assertThat(it.baseCode()).isEqualTo("SOF-001-3P");
        assertThat(it.unitPrice()).isEqualByComparingTo("38475.00");
        assertThat(it.netAmount()).isEqualByComparingTo("36551.25");
        assertThat(q.applyTax()).isTrue();
        assertThat(q.taxRate()).isEqualByComparingTo("16");
        assertThat(q.taxAmount()).isEqualByComparingTo("5848.20");
        assertThat(q.total()).isEqualByComparingTo("42399.45");
        assertThat(q.totalCost()).isEqualByComparingTo("25650.00");
        assertThat(it.materialsText()).contains("Nogal prueba", "Tela premium prueba");
        assertThat(it.manufacturingTimeText()).isEqualTo("8 a 10 semanas");
    }

    @Test
    void taxToggleOffRemovesVat() {
        data.asAdmin();
        var q = data.draft(List.of(data.simpleItem()));
        q = quotations.update(q.id(), new QuotationDtos.QuotationRequest(data.customerId, null, null, null, false, null, null, null,
                null, q.version()));
        assertThat(q.applyTax()).isFalse();
        assertThat(q.taxAmount()).isEqualByComparingTo("0");
        assertThat(q.total()).isEqualByComparingTo("4500.00");
    }

    @Test
    void customDimensionsFlowIntoQuotationOrderAndPdf() throws Exception {
        data.asAdmin();
        var before = products.get(data.productId);
        var q = data.draft(List.of(data.customItem("m", "2.70"), data.customItem("cm", "330")));
        var shorter = q.items().get(0);
        var longer = q.items().get(1);
        assertThat(shorter.customDimensions()).isTrue();
        assertThat(shorter.custom().factor()).isEqualByComparingTo("0.9");
        assertThat(shorter.custom().requestedLength()).isEqualByComparingTo("270");
        assertThat(shorter.custom().referenceCost()).isEqualByComparingTo("24150");
        assertThat(shorter.custom().adjustedCost()).isEqualByComparingTo("21735");
        assertThat(shorter.unitPrice()).isEqualByComparingTo("34852.50");
        assertThat(longer.unitPrice()).isEqualByComparingTo("42097.50");
        assertThat(shorter.dimensionsText()).contains("270");

        // El producto base no cambia
        var after = products.get(data.productId);
        assertThat(after.length()).isEqualByComparingTo(before.length());
        assertThat(after.pricing().unitPrice()).isEqualByComparingTo("38475.00");

        // El PDF muestra la medida solicitada pero no costos ni factores
        try (var doc = Loader.loadPDF(pdf.quotation(q.id(), null).content())) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("COTIZACIÓN", "SOF-001-3P", "270", "Medida especial");
            assertThat(text).doesNotContainIgnoringCase("costo").doesNotContainIgnoringCase("factor")
                    .doesNotContainIgnoringCase("margen").doesNotContain("24,150").doesNotContain("21,735");
        }

        // CONVERTIR EN PEDIDO desde borrador; la medida personalizada se copia al pedido
        var res = quotations.convertToOrder(q.id());
        assertThat(res.alreadyConverted()).isFalse();
        var order = orders.get(res.orderId());
        assertThat(order.items()).hasSize(2);
        assertThat(order.items().get(0).customDimensions()).isTrue();
        assertThat(order.items().get(0).custom().requestedLength()).isEqualByComparingTo("270");
        assertThat(order.items().get(0).unitPrice()).isEqualByComparingTo("34852.50");
        assertThat(order.total()).isEqualByComparingTo(quotations.get(q.id()).total());
        assertThat(quotations.get(q.id()).allowedActions()).contains("VIEW_ORDER").doesNotContain("CONVERT");

        try (var doc = Loader.loadPDF(pdf.order(res.orderId(), null).content())) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("PEDIDO", order.folio(), "Pagado", "Saldo");
            assertThat(text).doesNotContainIgnoringCase("costo");
        }
    }

    @Test
    void customMeasureValidations() {
        data.asAdmin();
        assertThatThrownBy(() -> data.draft(List.of(data.customItem("cm", "0")))).isInstanceOf(ApiException.class);
        var notEnabled = new QuotationDtos.ItemRequest(null, data.simpleProductId, 1, null, null,
                new PricingDtos.CustomDimensionsRequest("cm", new BigDecimal("70"), null, null, null), null);
        assertThatThrownBy(() -> data.draft(List.of(notEnabled))).isInstanceOf(ApiException.class);
        // Medida igual a la original: mismo precio
        var q = data.draft(List.of(data.customItem("cm", "300")));
        assertThat(q.items().get(0).unitPrice()).isEqualByComparingTo("38475.00");
    }

    @Test
    void pdfOptionsHideElementsAndKeepTotals() throws Exception {
        data.asAdmin();
        var q = data.draft(List.of(data.illustrativeItem(1, null)));
        var opts = new PdfOptions(false, false, false, false, false, false, false, false, false, false, false, null, null);
        quotations.updatePdfOptions(q.id(), opts);
        assertThat(quotations.get(q.id()).pdfOptions().measures()).isFalse();
        try (var doc = Loader.loadPDF(pdf.quotation(q.id(), null).content())) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).doesNotContain("MEDIDAS").doesNotContain("Condiciones de venta").doesNotContain("Tiempo de fabricación");
            assertThat(text).contains("Total");
        }
    }

    @Test
    void longQuotationProducesMultiplePages() throws Exception {
        data.asAdmin();
        List<QuotationDtos.ItemRequest> items = new ArrayList<>();
        for (int i = 0; i < 25; i++) items.add(data.illustrativeItem(1, null));
        var q = data.draft(items);
        try (var doc = Loader.loadPDF(pdf.quotation(q.id(), null).content())) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(2);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Página 1 de").contains("BORRADOR");
        }
    }

    @Test
    void historicalPricesArePreservedAfterMaterialChange() {
        data.asAdmin();
        var q = data.draft(List.of(data.illustrativeItem(1, null)));
        quotations.issue(q.id());
        BigDecimal before = quotations.get(q.id()).total();
        var draft = data.draft(List.of(data.illustrativeItem(1, null)));
        var draftOld = draft.items().get(0).unitPrice();
        var m = materials.get(data.matFabric);
        materials.update(m.id(), new MaterialService.MaterialRequest(m.name(), m.materialTypeId(), m.unitCode(), new BigDecimal("500"),
                null, null, true, m.version()));
        assertThat(quotations.get(q.id()).total()).isEqualByComparingTo(before);
        assertThat(quotations.get(draft.id()).items().get(0).unitPrice()).isEqualByComparingTo(draftOld);
        var refreshed = quotations.refreshPrices(draft.id());
        assertThat(refreshed.changes()).hasSize(1);
        assertThat(refreshed.quotation().items().get(0).unitPrice()).isGreaterThan(draftOld);
    }

    @Test
    void issuedQuotationCannotBeEditedButCanBeRevised() {
        data.asAdmin();
        var q = data.draft(List.of(data.simpleItem()));
        quotations.issue(q.id());
        assertThatThrownBy(() -> quotations.update(q.id(), new QuotationDtos.QuotationRequest(data.customerId, null, null, "x", null, null,
                null, null, null, null))).isInstanceOf(ApiException.class).hasMessageContaining("revisión");
        var rev = quotations.revision(q.id());
        assertThat(rev.folio()).isEqualTo(q.folio() + "-R1");
        assertThat(rev.status()).isEqualTo("DRAFT");
        quotations.issue(rev.id());
        assertThat(quotations.get(q.id()).status()).isEqualTo("CANCELLED");
    }

    @Test
    void conversionIsIdempotentEvenConcurrently() throws Exception {
        data.asAdmin();
        var q = data.draft(List.of(data.simpleItem()));
        quotations.issue(q.id());
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<QuotationDtos.ConvertResult>> results = new ArrayList<>();
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 4; i++) {
            results.add(pool.submit(() -> {
                data.asAdmin();
                start.await();
                try {
                    return quotations.convertToOrder(q.id());
                } catch (Exception e) {
                    return null;
                }
            }));
        }
        start.countDown();
        List<QuotationDtos.ConvertResult> ok = new ArrayList<>();
        for (var f : results) {
            var r = f.get(30, TimeUnit.SECONDS);
            if (r != null) ok.add(r);
        }
        pool.shutdown();
        assertThat(ok).isNotEmpty();
        assertThat(ok.stream().map(QuotationDtos.ConvertResult::orderId).distinct()).hasSize(1);
        assertThat(ok.stream().filter(r -> !r.alreadyConverted())).hasSize(1);
        data.asAdmin();
        assertThat(quotations.get(q.id()).status()).isEqualTo("CONVERTED");
        assertThat(orders.list(null, data.customerId, null, null, null, null, null, 0, 10, null).totalElements()).isEqualTo(1);
        assertThat(quotations.convertToOrder(q.id()).alreadyConverted()).isTrue();
    }

    @Test
    void invalidTransitionsAreRejected() {
        data.asAdmin();
        var q = data.draft(List.of(data.simpleItem()));
        assertThatThrownBy(() -> quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("ACCEPTED", null)))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> quotations.issue(data.draft(List.of()).id())).isInstanceOf(ApiException.class);
        var rejected = data.draft(List.of(data.simpleItem()));
        quotations.issue(rejected.id());
        quotations.changeStatus(rejected.id(), new QuotationDtos.StatusRequest("REJECTED", "No"));
        assertThatThrownBy(() -> quotations.convertToOrder(rejected.id())).isInstanceOf(ApiException.class);
    }

    @Test
    void discountAboveMaximumIsRejected() {
        data.asAdmin();
        assertThatThrownBy(() -> data.draft(List.of(data.illustrativeItem(1, new BigDecimal("25")))))
                .isInstanceOf(ApiException.class).hasMessageContaining("máximo");
    }

    @Test
    void userWithoutDiscountPermissionCannotDiscount() {
        data.as(data.operacionesId);
        var calc = new PricingDtos.CalculateRequest(data.productId, 1, PricingModel.DiscountType.PERCENT, BigDecimal.ONE, true, null);
        assertThatThrownBy(() -> pricing.calculate(calc)).isInstanceOf(ApiException.class);
    }

    @Test
    void pendingMaterialPriceBlocksQuotation() {
        data.asAdmin();
        Long type = types.findByNameIgnoreCase("Cristales").orElseThrow().getId();
        var pending = materials.create(new MaterialService.MaterialRequest("Cristal pendiente", type, "PZA", null, null, null, true, null));
        assertThat(pending.priceStatus()).isEqualTo("PENDING");
        assertThat(pending.unitPrice()).isNull();
        var d = products.get(data.simpleProductId);
        products.update(d.id(), new ProductDtos.ProductRequest(d.baseCode(), d.categoryId(), true, 8, 10, d.manufacturingTimeUnit(), null, "cm",
                d.length(), d.width(), d.height(), null, null, null, null, null, null, null, null, false, null, null, null, null, null, null,
                List.of(new ProductDtos.MaterialItem(data.matFabric, new BigDecimal("4"), null),
                        new ProductDtos.MaterialItem(pending.id(), BigDecimal.ONE, null)), d.version()));
        var detail = products.get(data.simpleProductId);
        assertThat(detail.pricing().valid()).isFalse();
        assertThat(detail.pricing().unitPrice()).isNull();
        assertThatThrownBy(() -> data.draft(List.of(data.simpleItem()))).isInstanceOf(ApiException.class)
                .hasMessageContaining("Falta configurar el precio del material");
    }

    @Test
    void ventasDoesNotReceiveCosts() {
        data.asAdmin();
        var q = data.draft(List.of(data.customItem("cm", "270")));
        data.as(data.ventasId);
        var seen = quotations.get(q.id());
        assertThat(seen.totalCost()).isNull();
        assertThat(seen.items().get(0).unitCost()).isNull();
        assertThat(seen.items().get(0).pricingSteps()).isNull();
        assertThat(seen.items().get(0).custom().referenceCost()).isNull();
        assertThat(seen.items().get(0).custom().factor()).isNull();
        var calc = pricing.calculate(new PricingDtos.CalculateRequest(data.productId, 1, null, null, true, null));
        assertThat(calc.cost()).isNull();
        assertThat(calc.steps()).noneMatch(s -> "COST".equals(s.kind()));
        assertThat(calc.total()).isEqualByComparingTo("44631.00");
        var product = products.get(data.productId);
        assertThat(product.materials().get(0).unitPrice()).isNull();
        assertThat(product.pricing().totalCost()).isNull();
    }
}
