package com.barbaro.api.flows;

import com.barbaro.api.common.ApiException;
import com.barbaro.api.documents.DocumentPdfService;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.barbaro.api.materials.BulkPriceService;
import com.barbaro.api.materials.MaterialService;
import com.barbaro.api.materials.MaterialTypeRepository;
import com.barbaro.api.orders.OrderService;
import com.barbaro.api.payments.PaymentEnums;
import com.barbaro.api.payments.PaymentService;
import com.barbaro.api.pricing.PricingDtos;
import com.barbaro.api.pricing.PricingModel;
import com.barbaro.api.pricing.PricingService;
import com.barbaro.api.products.Product;
import com.barbaro.api.products.ProductDtos;
import com.barbaro.api.products.ProductService;
import com.barbaro.api.quotations.QuotationDtos;
import com.barbaro.api.quotations.QuotationService;
import com.barbaro.api.support.IntegrationTest;
import com.barbaro.api.support.TestData;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Configurador de producto (tercera iteración): mano de obra fija, opciones personalizables, tarifa de telas,
 * historial y flujo cotización → PDF → pedido → anticipo. Datos ILUSTRATIVOS.
 *
 * Sofá SOF-090: carpintería $6,000 + tapicería $3,500 (fijas), tela 10 ML (estándar $500 o premium $1,000), incremento 50 %.
 */
class ConfiguratorIntegrationTest extends IntegrationTest {

    @Autowired ProductService products;
    @Autowired PricingService pricing;
    @Autowired MaterialService materials;
    @Autowired MaterialTypeRepository types;
    @Autowired QuotationService quotations;
    @Autowired OrderService orders;
    @Autowired PaymentService payments;
    @Autowired DocumentPdfService pdf;
    @Autowired BulkPriceService bulk;
    @Autowired FileService files;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    Long tStd, tPrem, standard, premium, sofa, fabricOption;

    private void setup(PricingModel.PricingMode mode, BigDecimal basePrice, BigDecimal freight, String freightMode, boolean freightAdjustable) {
        data.asAdmin();
        tStd = types.findByNameIgnoreCase("Tela estándar").orElseThrow().getId();
        tPrem = types.findByNameIgnoreCase("Tela premium").orElseThrow().getId();
        standard = materials.create(new MaterialService.MaterialRequest("Dove prueba", tStd, "ML", new BigDecimal("500"), null, null, true, null)).id();
        premium = materials.create(new MaterialService.MaterialRequest("Bouclé prueba", tPrem, "ML", new BigDecimal("1000"), null, null, true, null)).id();
        Long cat = jdbc.queryForObject("select id from categories where code = 'SOF'", Long.class);
        var detail = products.create(request("SOF-090", cat, mode, basePrice, freight, freightMode, freightAdjustable,
                List.of(new ProductDtos.LaborItem(PricingModel.LaborConcept.CARPENTRY, null, new BigDecimal("6000"), null, null),
                        new ProductDtos.LaborItem(PricingModel.LaborConcept.UPHOLSTERY, null, new BigDecimal("3500"), null, null)),
                List.of(fabric(standard)), List.of(), null));
        sofa = detail.id();
        fabricOption = detail.options().get(0).id();
    }

    private ProductDtos.OptionItem fabric(Long defaultMaterial) {
        return new ProductDtos.OptionItem(null, PricingModel.OptionKind.FABRIC, "Tela", PricingModel.OptionPricing.CONSUMPTION,
                new BigDecimal("10"), PricingModel.Scaling.LINEAR, List.of(tStd, tPrem), null, defaultMaterial, true);
    }

    static ProductDtos.ProductRequest request(String code, Long cat, PricingModel.PricingMode mode, BigDecimal basePrice, BigDecimal freight,
                                              String freightMode, boolean freightAdjustable, List<ProductDtos.LaborItem> labor,
                                              List<ProductDtos.OptionItem> options, List<ProductDtos.MaterialItem> materials,
                                              List<ProductDtos.ImageItem> images) {
        return new ProductDtos.ProductRequest(code, cat, true, 6, null, Product.TimeUnit.WEEKS, null, "cm",
                new BigDecimal("220"), new BigDecimal("95"), new BigDecimal("80"), null, null, null, null,
                null, "IN_COST", freight, freightMode, false, null, PricingModel.AdjustmentMethod.PROPORTIONAL,
                PricingModel.ReferenceSource.MATERIALS, null, null, null, materials, null,
                labor, options, mode, basePrice, freightAdjustable, false, images);
    }

    private PricingDtos.PricingResponse quote(Long materialId) {
        return pricing.calculate(new PricingDtos.CalculateRequest(sofa, 1, null, null, false, null,
                List.of(new PricingDtos.SelectionRequest(fabricOption, materialId)), null, null));
    }

    private QuotationDtos.ItemRequest item(Long materialId, int qty, BigDecimal freight) {
        return new QuotationDtos.ItemRequest(null, sofa, qty, null, null, null, null,
                List.of(new PricingDtos.SelectionRequest(fabricOption, materialId)), freight, null, null, null);
    }

    private QuotationDtos.QuotationDetail draft(List<QuotationDtos.ItemRequest> items) {
        return quotations.create(new QuotationDtos.QuotationRequest(data.customerId, null, null, null, true, null, null, null, items, null));
    }

    // 1 · Tela estándar: 10 m × $500 = $5,000
    @Test
    void standardFabricCostsFiveThousand() {
        setup(PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false);
        var r = quote(standard);
        assertThat(r.valid()).isTrue();
        assertThat(r.options().get(0).amount()).isEqualByComparingTo("5000.00");
        assertThat(r.options().get(0).quantity()).isEqualByComparingTo("10");
        assertThat(r.unitPrice()).isEqualByComparingTo("21750.00");   // (9,500 + 5,000) × 1.5
    }

    // 2 · Tela premium: 10 m × $1,000 = $10,000; el precio cambia con la regla comercial, no con la diferencia en crudo
    @Test
    void premiumFabricCostsTenThousandAndPriceFollowsCommercialRule() {
        setup(PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false);
        var std = quote(standard);
        var prem = quote(premium);
        assertThat(prem.options().get(0).amount()).isEqualByComparingTo("10000.00");
        assertThat(prem.unitPrice()).isEqualByComparingTo("29250.00");   // (9,500 + 10,000) × 1.5
        assertThat(prem.unitPrice().subtract(std.unitPrice())).isEqualByComparingTo("7500.00");   // 5,000 × 1.5, no 5,000
    }

    // 3 · La mano de obra fija no cambia al cambiar la tela
    @Test
    void fixedLaborDoesNotChange() {
        setup(PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false);
        var std = quote(standard);
        var prem = quote(premium);
        assertThat(std.laborTotal()).isEqualByComparingTo("9500.00");
        assertThat(prem.laborTotal()).isEqualByComparingTo("9500.00");
        assertThat(prem.labor()).extracting(PricingDtos.LaborLineDto::label)
                .containsExactly("Mano de obra de carpintería", "Mano de obra de tapicería");
        assertThat(products.get(sofa).laborTotal()).isEqualByComparingTo("9500.00");
    }

    // 4 · Partidas independientes: cada una con su tela, sin modificar el producto
    @Test
    void itemsAreIndependentAndDoNotModifyProduct() {
        setup(PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false);
        var q = draft(List.of(item(standard, 1, null), item(premium, 1, null)));
        assertThat(q.items().get(0).unitPrice()).isEqualByComparingTo("21750.00");
        assertThat(q.items().get(1).unitPrice()).isEqualByComparingTo("29250.00");
        assertThat(q.items().get(0).optionsText()).isEqualTo("Tela: Dove prueba · Tela estándar");
        assertThat(q.items().get(1).optionsText()).isEqualTo("Tela: Bouclé prueba · Tela premium");
        // Una sola tela por opción: la elegida sustituye a la predeterminada
        assertThat(q.items().get(1).components()).filteredOn(c -> c.kind().equals("OPTION")).hasSize(1);
        assertThat(products.get(sofa).options().get(0).defaultMaterialId()).isEqualTo(standard);

        // Editar sólo la cantidad de la segunda partida conserva su tela y su precio
        var reqs = List.of(
                new QuotationDtos.ItemRequest(q.items().get(0).id(), sofa, 1, null, null, null, null, q.items().get(0).selections(), null, null, null, null),
                new QuotationDtos.ItemRequest(q.items().get(1).id(), sofa, 3, null, null, null, null, q.items().get(1).selections(), null, null, null, null));
        q = quotations.update(q.id(), new QuotationDtos.QuotationRequest(data.customerId, null, null, null, true, null, null, null, reqs, q.version()));
        assertThat(q.items().get(1).netAmount()).isEqualByComparingTo("87750.00");
        assertThat(q.items().get(1).optionsText()).contains("Bouclé");
    }

    // 5 · Flete ajustable cobrado aparte: se suma una vez y el pedido no lo duplica
    @Test
    void freightIsNotDuplicatedIntoOrder() {
        setup(PricingModel.PricingMode.COST_PLUS, null, new BigDecimal("800"), "SEPARATE_CHARGE", true);
        var q = draft(List.of(item(standard, 2, new BigDecimal("1000"))));
        assertThat(q.freightAmount()).isEqualByComparingTo("2000.00");
        assertThat(q.items().get(0).freightAmount()).isEqualByComparingTo("1000.00");
        assertThat(q.items().get(0).unitPrice()).isEqualByComparingTo("21750.00");   // el flete aparte no entra al precio
        quotations.issue(q.id());
        var res = quotations.convertToOrder(q.id());
        var order = orders.get(res.orderId());
        assertThat(order.freightAmount()).isEqualByComparingTo(q.freightAmount());
        assertThat(order.total()).isEqualByComparingTo(q.total());
        assertThat(order.items().get(0).components()).filteredOn(c -> c.kind().equals("FREIGHT")).hasSize(1);

        // Un producto sin flete ajustable rechaza el ajuste
        jdbc.update("update products set freight_adjustable = false where id = ?", sofa);
        assertThatThrownBy(() -> draft(List.of(item(standard, 1, new BigDecimal("1500")))))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("FREIGHT_LOCKED");
    }

    // 6 · Actualización masiva: tela estándar $500 y tela premium $1,000 por ML, con vista previa y confirmación
    @Test
    void bulkUpdateSetsFabricRates() {
        data.asAdmin();
        Long tStd = types.findByNameIgnoreCase("Tela estándar").orElseThrow().getId();
        Long tPrem = types.findByNameIgnoreCase("Tela premium").orElseThrow().getId();
        assertThat(types.findById(tStd).orElseThrow().isBulkPricing()).isTrue();
        assertThat(types.findById(tStd).orElseThrow().getStandardPrice()).isEqualByComparingTo("500");
        assertThat(types.findById(tPrem).orElseThrow().getStandardPrice()).isEqualByComparingTo("1000");
        materials.create(new MaterialService.MaterialRequest("Lino prueba", tStd, "ML", new BigDecimal("380"), null, null, true, null));
        materials.create(new MaterialService.MaterialRequest("Algodón prueba", tStd, "ML", null, null, null, true, null));

        var preview = bulk.preview(tStd, null, null);
        assertThat(preview.newPrice()).isEqualByComparingTo("500.00");
        assertThat(preview.unit()).isEqualTo("ML");
        assertThat(preview.affected()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from materials where unit_price = 500 and material_type_id = ?", Integer.class, tStd)).isZero();

        assertThatThrownBy(() -> bulk.apply(tStd, new BulkPriceService.ApplyRequest(new BigDecimal("500"), "ML", 5)))
                .isInstanceOf(ApiException.class);
        var applied = bulk.apply(tStd, new BulkPriceService.ApplyRequest(new BigDecimal("500"), "ML", 2));
        assertThat(applied.updated()).isEqualTo(2);
        assertThat(applied.preview().affected()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from material_price_changes where source = 'BULK_UPDATE'", Integer.class)).isEqualTo(2);

        // Tela premium de los datos de prueba ($400) → $1,000
        var prem = bulk.apply(tPrem, new BulkPriceService.ApplyRequest(new BigDecimal("1000"), "ML", bulk.preview(tPrem, new BigDecimal("1000"), "ML").affected()));
        assertThat(prem.updated()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select unit_price from materials where id = ?", BigDecimal.class, data.matFabric)).isEqualByComparingTo("1000");

        // Un tipo sin tarifa general (piel) no admite actualización masiva
        Long piel = types.findByNameIgnoreCase("Piel").map(t -> t.getId()).orElse(null);
        if (piel != null) assertThatThrownBy(() -> bulk.preview(piel, new BigDecimal("1"), null)).isInstanceOf(ApiException.class);

        // Ventas no puede usar la herramienta
        data.as(data.ventasId);
        assertThatThrownBy(() -> bulk.preview(tStd, null, null)).isInstanceOf(RuntimeException.class);
    }

    // 7 · Cotizaciones y pedidos emitidos conservan sus importes aunque cambie la tarifa
    @Test
    void historicalDocumentsKeepTheirAmounts() {
        setup(PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false);
        var q = draft(List.of(item(premium, 1, null)));
        quotations.issue(q.id());
        BigDecimal total = q.total();
        var res = quotations.convertToOrder(q.id());

        bulk.apply(tPrem, new BulkPriceService.ApplyRequest(new BigDecimal("1500"), "ML", bulk.preview(tPrem, new BigDecimal("1500"), "ML").affected()));
        jdbc.update("update product_labor set amount = 9999 where product_id = ?", sofa);

        var again = quotations.get(q.id());
        assertThat(again.total()).isEqualByComparingTo(total);
        assertThat(again.items().get(0).unitPrice()).isEqualByComparingTo("29250.00");
        assertThat(again.items().get(0).components()).filteredOn(c -> c.kind().equals("OPTION"))
                .first().extracting(QuotationDtos.ComponentDto::unitPrice).satisfies(p -> assertThat((BigDecimal) p).isEqualByComparingTo("1000"));
        assertThat(orders.get(res.orderId()).total()).isEqualByComparingTo(total);
    }

    // 8 · Alta de producto con mano de obra, opciones, precio base y validación de duplicados
    @Test
    void productCreationWithBasePriceAndDuplicateValidation() {
        setup(PricingModel.PricingMode.BASE_PLUS_OPTIONS, new BigDecimal("25000"), null, "IN_COST", false);
        var detail = products.get(sofa);
        assertThat(detail.pricingMode()).isEqualTo(PricingModel.PricingMode.BASE_PLUS_OPTIONS);
        assertThat(detail.labor()).hasSize(2);
        assertThat(detail.options().get(0).typeNames()).containsExactlyInAnyOrder("Tela estándar", "Tela premium");
        assertThat(detail.pricing().unitPrice()).isEqualByComparingTo("25000.00");
        assertThat(quote(standard).unitPrice()).isEqualByComparingTo("25000.00");
        var prem = quote(premium);
        assertThat(prem.personalizationAdjustment()).isEqualByComparingTo("7500.00");
        assertThat(prem.unitPrice()).isEqualByComparingTo("32500.00");

        // Precio fijo: la tela no modifica el precio
        Long cat = jdbc.queryForObject("select id from categories where code = 'SOF'", Long.class);
        var fixed = products.create(request("SOF-091", cat, PricingModel.PricingMode.FIXED_PRICE, new BigDecimal("30000"), null, "IN_COST", false,
                List.of(new ProductDtos.LaborItem(PricingModel.LaborConcept.CARPENTRY, null, new BigDecimal("6000"), null, null)),
                List.of(fabric(standard)), List.of(), null));
        var fixedQuote = pricing.calculate(new PricingDtos.CalculateRequest(fixed.id(), 1, null, null, false, null,
                List.of(new PricingDtos.SelectionRequest(fixed.options().get(0).id(), premium)), null, null));
        assertThat(fixedQuote.unitPrice()).isEqualByComparingTo("30000.00");

        // Carpintería como mano de obra fija y además como material fijo: se rechaza
        assertThatThrownBy(() -> products.create(request("SOF-092", cat, PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false,
                List.of(new ProductDtos.LaborItem(PricingModel.LaborConcept.CARPENTRY, null, new BigDecimal("6000"), null, null)),
                List.of(), List.of(new ProductDtos.MaterialItem(data.matCarp, BigDecimal.ONE, PricingModel.Scaling.FIXED)), null)))
                .isInstanceOf(ApiException.class).hasMessageContaining("carpintería");
        // Una tela fija y además personalizable: se rechaza
        assertThatThrownBy(() -> products.create(request("SOF-093", cat, PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false,
                List.of(), List.of(fabric(standard)), List.of(new ProductDtos.MaterialItem(premium, BigDecimal.TEN, PricingModel.Scaling.LINEAR)), null)))
                .isInstanceOf(ApiException.class).hasMessageContaining("personalizable");
        // Mano de obra pendiente bloquea la cotización con un mensaje claro
        var pending = products.create(request("SOF-094", cat, PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false,
                List.of(new ProductDtos.LaborItem(PricingModel.LaborConcept.UPHOLSTERY, null, null, null, null)), List.of(fabric(standard)), List.of(), null));
        assertThatThrownBy(() -> draft(List.of(new QuotationDtos.ItemRequest(null, pending.id(), 1, null, null, null, null))))
                .isInstanceOf(ApiException.class).hasMessageContaining("Mano de obra de tapicería");
    }

    // 9 · Fotografías: alta, principal, reemplazo, baja y sin duplicados
    @Test
    void productPhotos() throws Exception {
        setup(PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false);
        byte[] a = png(0x402622), b = png(0x9B846D);
        var fa = files.store(a, "frente.jpg".replace("jpg", "png"), StoredFile.Purpose.PRODUCT_IMAGE);
        var again = files.store(a, "frente-copia.png", StoredFile.Purpose.PRODUCT_IMAGE);
        assertThat(again.id()).isEqualTo(fa.id());   // mismo contenido: no se duplica
        var fb = files.store(b, "lado.png", StoredFile.Purpose.PRODUCT_IMAGE);
        assertThat(fb.thumbUrl()).isNotBlank();
        assertThatThrownBy(() -> files.store("hola".getBytes(), "texto.png", StoredFile.Purpose.PRODUCT_IMAGE)).isInstanceOf(ApiException.class);

        var d = products.get(sofa);
        Long cat = d.categoryId();
        var req = request("SOF-090", cat, PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false, null, null, null,
                List.of(new ProductDtos.ImageItem(fa.id(), false), new ProductDtos.ImageItem(fb.id(), true)));
        d = products.update(sofa, withVersion(req, d.version()));
        assertThat(d.images()).hasSize(2);
        assertThat(d.images()).filteredOn(ProductDtos.ImageDto::main).first().extracting(i -> i.file().id()).isEqualTo(fb.id());
        // Eliminar una (la otra queda como principal)
        d = products.update(sofa, withVersion(request("SOF-090", cat, PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false, null, null, null,
                List.of(new ProductDtos.ImageItem(fa.id(), false))), d.version()));
        assertThat(d.images()).hasSize(1);
        assertThat(d.images().get(0).main()).isTrue();
        assertThat(jdbc.queryForObject("select linked from stored_files where id = ?", Boolean.class, fb.id())).isFalse();
        // La configuración (mano de obra y opciones) no se tocó al enviar sólo fotografías
        assertThat(d.labor()).hasSize(2);
        assertThat(d.options()).hasSize(1);
    }

    private static ProductDtos.ProductRequest withVersion(ProductDtos.ProductRequest r, Long version) {
        return new ProductDtos.ProductRequest(r.baseCode(), r.categoryId(), r.active(), r.manufacturingTimeValue(), r.manufacturingTimeMax(),
                r.manufacturingTimeUnit(), r.internalNotes(), r.dimensionUnit(), r.length(), r.width(), r.height(), r.diameter(),
                r.specialDimensions(), r.markupStrategy(), r.markupPercent(), r.packagingCost(), r.packagingMode(), r.freightCost(),
                r.freightMode(), r.customDimensionsEnabled(), r.referenceDimension(), r.adjustmentMethod(), r.referenceCostSource(),
                r.supplierReferenceCost(), r.customMinMeasure(), r.customMaxMeasure(), r.materials(), version, r.labor(), r.options(),
                r.pricingMode(), r.basePrice(), r.freightAdjustable(), r.packagingAdjustable(), r.images());
    }

    private static byte[] png(int rgb) throws Exception {
        BufferedImage img = new BufferedImage(8, 6, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 8; x++) for (int y = 0; y < 6; y++) img.setRGB(x, y, rgb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    // 11 · Seguridad: una solicitud directa a la API no puede alterar la mano de obra fija ni usar materiales incompatibles
    @Test
    void directApiCannotChangeFixedLabor() throws Exception {
        setup(PricingModel.PricingMode.COST_PLUS, null, null, "IN_COST", false);
        String token = login("ventas@test.local");
        Map<String, Object> tampered = Map.of("customerId", data.customerId, "applyTax", true, "items", List.of(Map.of(
                "productId", sofa, "quantity", 1,
                "selections", List.of(Map.of("optionId", fabricOption, "materialId", standard)),
                "fixedLabor", List.of(Map.of("concept", "CARPENTRY", "amount", 1)))));
        mvc.perform(post("/api/v1/quotations").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(tampered)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FIXED_LABOR_LOCKED"));

        Map<String, Object> incompatible = Map.of("customerId", data.customerId, "applyTax", true, "items", List.of(Map.of(
                "productId", sofa, "quantity", 1, "selections", List.of(Map.of("optionId", fabricOption, "materialId", data.matWood)))));
        mvc.perform(post("/api/v1/quotations").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(incompatible)))
                .andExpect(status().isUnprocessableEntity());

        // La mano de obra vigente sí se acepta; ventas no ve los importes
        Map<String, Object> ok = Map.of("customerId", data.customerId, "applyTax", true, "items", List.of(Map.of(
                "productId", sofa, "quantity", 1, "selections", List.of(Map.of("optionId", fabricOption, "materialId", standard)),
                "fixedLabor", List.of(Map.of("concept", "CARPENTRY")))));
        mvc.perform(post("/api/v1/quotations").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(ok)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].unitPrice").value(21750.00))
                .andExpect(jsonPath("$.items[0].unitCost").doesNotExist());

        // Ventas no puede cambiar importes de mano de obra en la ficha
        mvc.perform(get("/api/v1/pricing/configurator/" + sofa).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.labor[0].amount").doesNotExist())
                .andExpect(jsonPath("$.options[0].candidates[0].priceDelta").exists());
    }

    private String login(String email) throws Exception {
        var r = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("email", email, "password", TestData.PASSWORD)))).andReturn();
        JsonNode n = mapper.readTree(r.getResponse().getContentAsString());
        return n.get("accessToken").asText();
    }

    // 12 · Integración: cotización → PDF → pedido → anticipo
    @Test
    void quotationPdfOrderAdvance() throws Exception {
        setup(PricingModel.PricingMode.COST_PLUS, null, new BigDecimal("1200"), "SEPARATE_CHARGE", false);
        var q = draft(List.of(item(premium, 1, null)));
        try (var doc = Loader.loadPDF(pdf.quotation(q.id(), null).content())) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("SOF-090", "Tela: Bouclé prueba · Tela premium", "Flete", "IVA");
            assertThat(text).doesNotContain("Mano de obra", "6,000.00", "3,500.00", "10,000.00");   // sin costos internos
        }
        quotations.issue(q.id());
        var res = quotations.convertToOrder(q.id());
        var order = orders.get(res.orderId());
        assertThat(order.items().get(0).optionsText()).isEqualTo("Tela: Bouclé prueba · Tela premium");
        assertThat(order.items().get(0).unitPrice()).isEqualByComparingTo("29250.00");
        assertThat(order.freightAmount()).isEqualByComparingTo("1200.00");
        try (var doc = Loader.loadPDF(pdf.order(res.orderId(), null).content())) {
            assertThat(new PDFTextStripper().getText(doc)).contains("Bouclé prueba");
        }
        payments.registerCustomerPayment(res.orderId(), new PaymentService.PaymentRequest(LocalDate.now(), order.advanceRequired(),
                PaymentEnums.Method.TRANSFER, null, null, null, null, null));
        var paid = orders.get(res.orderId());
        assertThat(paid.totalPaid()).isEqualByComparingTo(order.advanceRequired());
        assertThat(paid.balance()).isEqualByComparingTo(order.total().subtract(order.advanceRequired()));
    }
}
