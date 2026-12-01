package com.barbaro.api.flows;

import com.barbaro.api.common.ApiException;
import com.barbaro.api.materials.MaterialService;
import com.barbaro.api.orders.OrderService;
import com.barbaro.api.pricing.PricingDtos;
import com.barbaro.api.pricing.PricingModel;
import com.barbaro.api.pricing.PricingService;
import com.barbaro.api.quotations.QuotationDtos;
import com.barbaro.api.quotations.QuotationPdfService;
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
    @Autowired QuotationPdfService pdf;
    @Autowired PricingService pricing;
    @Autowired MaterialService materials;
    @Autowired OrderService orders;

    @Test
    void illustrativeCaseThroughQuotation() {
        data.asAdmin();
        var q = data.draft(List.of(data.illustrativeItem(1, new BigDecimal("5"))));
        assertThat(q.items()).hasSize(1);
        var it = q.items().get(0);
        assertThat(it.configCode()).isEqualTo("SOF-001-3P-NOG-PRE");
        assertThat(it.unitPrice()).isEqualByComparingTo("42525.00");
        assertThat(it.netAmount()).isEqualByComparingTo("40398.75");
        assertThat(q.taxAmount()).isEqualByComparingTo("6463.80");
        assertThat(q.total()).isEqualByComparingTo("46862.55");
        assertThat(q.totalCost()).isEqualByComparingTo("28350.00");
        assertThat(q.advanceRequired()).isEqualByComparingTo("28117.53");
    }

    @Test
    void multipleItemsDiscountsAndPdfWithoutCosts() throws Exception {
        data.asAdmin();
        var q = data.draft(List.of(data.illustrativeItem(2, null), data.simpleItem()));
        q = quotations.update(q.id(), new QuotationDtos.QuotationRequest(data.customerId, null, "Av. Prueba 1", "Nota", null, null,
                "PERCENT", new BigDecimal("5"), new BigDecimal("1000"), new BigDecimal("300"),
                q.items().stream().map(i -> new QuotationDtos.ItemRequest(i.id(), i.productId(), i.sizeId(),
                        i.options().stream().map(o -> new PricingDtos.SelectionRequest(o.attributeId(), o.optionId())).toList(),
                        i.quantity(), null, null, null)).toList(), q.version()));
        assertThat(q.items()).hasSize(2);
        assertThat(q.generalDiscountAmount()).isPositive();
        assertThat(q.freightAmount()).isEqualByComparingTo("1000.00");
        var issued = quotations.issue(q.id());
        assertThat(issued.status()).isEqualTo("ISSUED");
        var file = pdf.generate(q.id());
        assertThat(file.fileName()).isEqualTo("Cotizacion_" + q.folio().replace("-", "_") + ".pdf");
        try (var doc = Loader.loadPDF(file.content())) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Cotización", q.folio(), "Sofá Prueba", "SOF-001-3P-");
            assertThat(text).doesNotContainIgnoringCase("costo").doesNotContainIgnoringCase("utilidad").doesNotContainIgnoringCase("margen");
        }
    }

    @Test
    void longQuotationProducesMultiplePages() throws Exception {
        data.asAdmin();
        List<QuotationDtos.ItemRequest> items = new ArrayList<>();
        for (int i = 0; i < 25; i++) items.add(data.illustrativeItem(1, null));
        var q = data.draft(items);
        try (var doc = Loader.loadPDF(pdf.generate(q.id()).content())) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(2);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Página 1 de").contains("BORRADOR");
        }
    }

    @Test
    void historicalPricesArePreservedAfterMaterialChange() {
        data.asAdmin();
        var item = new QuotationDtos.ItemRequest(null, data.productId, data.size3p, List.of(
                new PricingDtos.SelectionRequest(data.attrWood, data.optEncino), new PricingDtos.SelectionRequest(data.attrFabric, data.optPremium)), 1, null, null, null);
        var q = data.draft(List.of(item));
        quotations.issue(q.id());
        BigDecimal before = quotations.get(q.id()).total();
        // Cambia el precio de la regla premium (equivalente a actualizar el precio del material/rango)
        var rule = pricing.listRules("Premium", null, null, null, null, null, null, 0, 10, null).content().get(0);
        pricing.updateRule(rule.id(), new PricingDtos.RuleRequest(rule.name(), null, rule.targetType(), null, null, rule.gradeId(), null, null,
                rule.ruleType(), rule.baseType(), null, new BigDecimal("500"), "ML", 100, false, true, rule.version()));
        assertThat(quotations.get(q.id()).total()).isEqualByComparingTo(before);
        // Un borrador nuevo sí toma el precio vigente; "Actualizar precios" informa el cambio
        var draft = data.draft(List.of(item));
        var draftOld = draft.items().get(0).unitPrice();
        pricing.updateRule(rule.id(), new PricingDtos.RuleRequest(rule.name(), null, rule.targetType(), null, null, rule.gradeId(), null, null,
                rule.ruleType(), rule.baseType(), null, new BigDecimal("600"), "ML", 100, false, true, rule.version() + 1));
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
                null, null, null, null, null, null))).isInstanceOf(ApiException.class).hasMessageContaining("revisión");
        var rev = quotations.revision(q.id());
        assertThat(rev.folio()).isEqualTo(q.folio() + "-R1");
        assertThat(rev.status()).isEqualTo("DRAFT");
        quotations.issue(rev.id());
        assertThat(quotations.get(q.id()).status()).isEqualTo("CANCELLED");
    }

    @Test
    void conversionOnlyOnceEvenConcurrently() throws Exception {
        data.asAdmin();
        var q = data.draft(List.of(data.simpleItem()));
        quotations.issue(q.id());
        assertThatThrownBy(() -> quotations.convertToOrder(q.id())).isInstanceOf(ApiException.class);
        quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("SENT", null));
        quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("ACCEPTED", null));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<Boolean>> results = new ArrayList<>();
        CountDownLatch start = new CountDownLatch(1);
        for (int i = 0; i < 4; i++) {
            results.add(pool.submit(() -> {
                data.asAdmin();
                start.await();
                try {
                    quotations.convertToOrder(q.id());
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }));
        }
        start.countDown();
        int ok = 0;
        for (Future<Boolean> f : results) if (f.get(30, TimeUnit.SECONDS)) ok++;
        pool.shutdown();
        assertThat(ok).isEqualTo(1);
        assertThat(quotations.get(q.id()).status()).isEqualTo("CONVERTED");
        assertThat(orders.list(null, data.customerId, null, null, null, null, null, 0, 10, null).totalElements()).isEqualTo(1);
    }

    @Test
    void invalidTransitionsAreRejected() {
        data.asAdmin();
        var q = data.draft(List.of(data.simpleItem()));
        assertThatThrownBy(() -> quotations.changeStatus(q.id(), new QuotationDtos.StatusRequest("ACCEPTED", null)))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> quotations.issue(data.draft(List.of()).id())).isInstanceOf(ApiException.class);
    }

    @Test
    void discountAboveMaximumIsRejected() {
        data.asAdmin();
        assertThatThrownBy(() -> data.draft(List.of(data.illustrativeItem(1, new BigDecimal("25")))))
                .isInstanceOf(ApiException.class).hasMessageContaining("máximo");
    }

    @Test
    void salesUserWithoutDiscountPermissionCannotDiscount() {
        // Ventas tiene QUOTATIONS_DISCOUNT; Operaciones no puede ni crear cotizaciones
        data.as(data.operacionesId);
        var calc = new PricingDtos.CalculateRequest(data.productId, data.size3p, List.of(), 1, PricingModel.DiscountType.PERCENT, BigDecimal.ONE);
        assertThatThrownBy(() -> pricing.calculate(calc)).isInstanceOf(ApiException.class);
    }

    @Test
    void missingConfigurationBlocksQuotation() {
        data.asAdmin();
        var q = new QuotationDtos.ItemRequest(null, data.productId, null, List.of(), 1, null, null, null);
        assertThatThrownBy(() -> data.draft(List.of(q))).isInstanceOf(ApiException.class).hasMessageContaining("tamaño");
    }

    @Test
    void ventasDoesNotReceiveCosts() {
        data.asAdmin();
        var q = data.draft(List.of(data.simpleItem()));
        data.as(data.ventasId);
        var seen = quotations.get(q.id());
        assertThat(seen.totalCost()).isNull();
        assertThat(seen.items().get(0).unitCost()).isNull();
        assertThat(seen.items().get(0).pricingSteps()).isNull();
        var calc = pricing.calculate(new PricingDtos.CalculateRequest(data.productId, data.size3p, List.of(
                new PricingDtos.SelectionRequest(data.attrWood, data.optNogal), new PricingDtos.SelectionRequest(data.attrFabric, data.optPremium)), 1, null, null));
        assertThat(calc.cost()).isNull();
        assertThat(calc.steps()).noneMatch(s -> "COST".equals(s.kind()));
        assertThat(calc.total()).isEqualByComparingTo("49329.00");
    }
}
