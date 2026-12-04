package com.barbaro.api.documents;

import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Money;
import com.barbaro.api.files.FileService;
import com.barbaro.api.orders.Order;
import com.barbaro.api.orders.OrderItem;
import com.barbaro.api.orders.OrderItemRepository;
import com.barbaro.api.orders.OrderRepository;
import com.barbaro.api.orders.OrderService;
import com.barbaro.api.payments.CustomerPayment;
import com.barbaro.api.payments.CustomerPaymentRepository;
import com.barbaro.api.payments.PaymentEnums;
import com.barbaro.api.quotations.Quotation;
import com.barbaro.api.quotations.QuotationItem;
import com.barbaro.api.quotations.QuotationItemRepository;
import com.barbaro.api.quotations.QuotationService;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import com.barbaro.api.settings.CompanySettings;
import com.barbaro.api.settings.SettingsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * PDF comercial de cotizaciones ("COTIZACIÓN") y pedidos ("PEDIDO"), con Apache PDFBox.
 *
 * <p>Lista blanca explícita: sólo se imprimen los campos de {@link Doc} y {@link Line}. Esas estructuras no
 * contienen costos, factores de ajuste, costos de referencia, márgenes, utilidades ni proveedores, así que
 * ninguna opción de visibilidad puede exponerlos.
 */
@Service
public class DocumentPdfService {
    private static final Logger log = LoggerFactory.getLogger(DocumentPdfService.class);

    private static final Color COFFEE = new Color(0x40, 0x26, 0x22);
    private static final Color CHARCOAL = new Color(0x24, 0x23, 0x21);
    private static final Color GRAY = new Color(0x77, 0x73, 0x6D);
    private static final Color BORDER = new Color(0xE6, 0xDF, 0xD6);
    private static final Color IVORY = new Color(0xF5, 0xF2, 0xED);
    private static final Color TAUPE = new Color(0x9B, 0x84, 0x6D);

    private static final float MARGIN = 36f;
    private static final float HEADER_H = 96f;
    private static final float FOOTER_H = 34f;
    private static final float TABLE_HEAD_H = 22f;
    private static final float IMG_W = 78f, IMG_H = 62f;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", Locale.forLanguageTag("es-MX"));

    private final QuotationService quotations;
    private final QuotationItemRepository quotationItems;
    private final OrderRepository orders;
    private final OrderItemRepository orderItems;
    private final OrderService orderService;
    private final CustomerPaymentRepository payments;
    private final SettingsService settings;
    private final FileService files;
    private final ObjectMapper mapper;
    private final com.barbaro.api.quotations.QuotationItemOptionRepository itemOptions;

    public DocumentPdfService(QuotationService quotations, QuotationItemRepository quotationItems, OrderRepository orders,
                              OrderItemRepository orderItems, OrderService orderService, CustomerPaymentRepository payments,
                              SettingsService settings, FileService files, ObjectMapper mapper,
                              com.barbaro.api.quotations.QuotationItemOptionRepository itemOptions) {
        this.itemOptions = itemOptions;
        this.quotations = quotations;
        this.quotationItems = quotationItems;
        this.orders = orders;
        this.orderItems = orderItems;
        this.orderService = orderService;
        this.payments = payments;
        this.settings = settings;
        this.files = files;
        this.mapper = mapper;
    }

    public record Pdf(String fileName, byte[] content) {}

    public static ResponseEntity<byte[]> response(Pdf file, boolean download) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.builder(download ? "attachment" : "inline")
                        .filename(file.fileName()).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(file.content());
    }

    // ------------------------------------------------------------------ modelo de impresión (lista blanca)

    /** Partida imprimible: sólo datos comerciales. options: características elegidas (tela, madera…), nunca costos. */
    record Line(String code, String category, Long imageFileId, String description, String dimensions, boolean custom,
                String materials, String manufacturingTime, int quantity, BigDecimal unitPrice, BigDecimal gross,
                BigDecimal discount, BigDecimal net, List<String> options) {}

    record PaymentLine(LocalDate date, String folio, String method, String reference, BigDecimal amount, BigDecimal paidAfter,
                       BigDecimal balanceAfter) {}

    record Doc(String title, String fileName, String folio, LocalDate date, String secondDateLabel, LocalDate secondDate,
               boolean draft, String customerName, String customerWhatsapp, String customerEmail, String responsible,
               String deliveryAddress, String notes, List<com.barbaro.api.settings.SettingsService.TermSnapshot> terms,
               List<Line> lines, BigDecimal productsSubtotal, BigDecimal discounts, BigDecimal freight, BigDecimal packaging,
               boolean applyTax, BigDecimal taxRate, BigDecimal tax, BigDecimal total, String currency, BigDecimal advancePercent,
               BigDecimal advanceRequired, BigDecimal paid, BigDecimal balance, List<PaymentLine> payments) {}

    // ------------------------------------------------------------------ cotización

    @Transactional(readOnly = true)
    public Pdf quotation(Long id, PdfOptions override) {
        Quotation q = quotations.find(id);
        PdfOptions o = override != null ? override.merged() : PdfOptions.parse(mapper, q.getPdfOptions());
        List<QuotationItem> qItems = quotationItems.findByQuotationIdOrderBySortOrderAscIdAsc(id);
        Map<Long, List<String>> opts = qItems.isEmpty() ? Map.of()
                : itemOptions.findByItemIdInOrderBySortOrderAscIdAsc(qItems.stream().map(QuotationItem::getId).toList()).stream()
                .collect(java.util.stream.Collectors.groupingBy(com.barbaro.api.quotations.QuotationItemOption::getItemId,
                        java.util.stream.Collectors.mapping(x -> x.getAttributeName() + ": " + x.getOptionName(), java.util.stream.Collectors.toList())));
        List<Line> lines = qItems.stream().map(i -> line(i, opts.getOrDefault(i.getId(), List.of()))).toList();
        Doc d = new Doc("Cotización", "Cotizacion_" + clean(q.getFolio()), q.getFolio(), q.getQuoteDate(), "Vigencia", q.getValidUntil(),
                q.getStatus() == Quotation.Status.DRAFT, q.getCustomerName(), q.getCustomerPhone(), q.getCustomerEmail(),
                q.getResponsibleName(), q.getDeliveryAddress(), q.getNotes(), quotations.terms(q.getTermsSnapshot()), lines,
                q.getProductsSubtotal(), q.getLineDiscountsTotal().add(q.getGeneralDiscountAmount()), q.getFreightAmount(),
                q.getPackagingAmount(), q.isApplyTax(), q.getTaxRate(), q.getTaxAmount(), q.getTotal(), q.getCurrency(),
                q.getAdvancePercent(), q.getAdvanceRequired(), null, null, List.of());
        return render(d, o);
    }

    private Line line(QuotationItem i, List<String> options) {
        LineSnapshot s = i.getSnapshot();
        return new Line(i.getBaseCode(), i.getCategoryName(), i.getImageFileId(), i.getDescription(), i.getDimensionsText(),
                s != null && s.isCustomDimensions(), s == null ? null : s.getMaterialsText(), s == null ? null : s.getManufacturingTimeText(),
                i.getQuantity(), i.getUnitPrice(), i.getGrossAmount(), i.getDiscountAmount(), i.getNetAmount(), options);
    }

    // ------------------------------------------------------------------ pedido

    @Transactional(readOnly = true)
    public Pdf order(Long id, PdfOptions override) {
        Order ord = orders.findById(id).orElseThrow(() -> ApiException.notFound("El pedido"));
        PdfOptions o = override != null ? override.merged() : PdfOptions.parse(mapper, ord.getPdfOptions());
        boolean money = CurrentUser.has(Perms.CUSTOMER_PAYMENTS_VIEW);
        List<Line> lines = orderItems.findByOrderIdOrderBySortOrderAscIdAsc(id).stream().map(this::line).toList();
        List<PaymentLine> pays = new ArrayList<>();
        if (money) {
            BigDecimal paid = BigDecimal.ZERO;
            for (CustomerPayment p : payments.findByOrderIdOrderByPaymentDateAscIdAsc(id)) {
                if (p.getStatus() != PaymentEnums.Status.VALID) continue;
                paid = paid.add(p.getAmount());
                pays.add(new PaymentLine(p.getPaymentDate(), p.getFolio(), methodName(p.getMethod()), p.getReference(), p.getAmount(),
                        Money.money(paid), Money.money(ord.getTotal().subtract(paid))));
            }
        }
        Doc d = new Doc("Pedido", "Pedido_" + clean(ord.getFolio()), ord.getFolio(),
                ord.getCreatedAt() == null ? LocalDate.now() : LocalDate.ofInstant(ord.getCreatedAt(), java.time.ZoneId.of("America/Mexico_City")),
                ord.getEstimatedDelivery() == null ? null : "Entrega estimada", ord.getEstimatedDelivery(), false, ord.getCustomerName(),
                ord.getCustomerPhone(), ord.getCustomerEmail(), null, ord.getDeliveryAddress(),
                ord.getQuotationNotes(), orderService.terms(ord), lines, ord.getProductsSubtotal(), ord.getDiscountAmount(),
                ord.getFreightAmount(), ord.getPackagingAmount(), ord.isApplyTax(), ord.getTaxRate(), ord.getTaxAmount(), ord.getTotal(),
                ord.getCurrency(), ord.getAdvancePercent(), ord.getAdvanceRequired(), money ? ord.getTotalPaid() : null,
                money ? ord.getBalance() : null, pays);
        return render(d, o);
    }

    private Line line(OrderItem i) {
        LineSnapshot s = i.getSnapshot();
        return new Line(i.getBaseCode(), i.getCategoryName(), i.getImageFileId(), i.getDescription(), i.getDimensionsText(),
                s != null && s.isCustomDimensions(), s == null ? null : s.getMaterialsText(), s == null ? null : s.getManufacturingTimeText(),
                i.getQuantity(), i.getUnitPrice(), i.getGrossAmount() == null ? i.getNetAmount() : i.getGrossAmount(),
                i.getDiscountAmount(), i.getNetAmount(), optionLines(i.getOptionsText()));
    }

    /** El texto de opciones del pedido viene como «Tela: Dove · Tela estándar · Madera: Nogal»; se separa por característica. */
    static List<String> optionLines(String text) {
        if (text == null || text.isBlank()) return List.of();
        List<String> out = new ArrayList<>();
        for (String part : text.split(" · ")) {
            if (part.contains(": ") || out.isEmpty()) out.add(part);
            else out.set(out.size() - 1, out.get(out.size() - 1) + " · " + part);
        }
        return out;
    }

    // ------------------------------------------------------------------ render

    private Pdf render(Doc d, PdfOptions o) {
        CompanySettings company = settings.entity();
        try (PDDocument doc = new PDDocument()) {
            new Renderer(doc, d, o, company).render();
            PDDocumentInformation info = doc.getDocumentInformation();
            info.setTitle(d.title() + " " + d.folio());
            info.setAuthor(company.getTradeName());
            info.setCreator("Sistema administrativo Barbaro");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return new Pdf(d.fileName() + ".pdf", out.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo generar el PDF", e);
        }
    }

    private final class Renderer {
        final PDDocument doc;
        final Doc d;
        final PdfOptions o;
        final CompanySettings company;
        final PDFont serif, serifBold, sans, sansBold;
        final PDRectangle size = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()); // horizontal
        final Map<Long, PDImageXObject> imageCache = new HashMap<>();
        final List<String> cols = new ArrayList<>();
        final List<Float> widths = new ArrayList<>();
        PDImageXObject logo;
        PDPageContentStream cs;
        float y;

        Renderer(PDDocument doc, Doc d, PdfOptions o, CompanySettings company) throws IOException {
            this.doc = doc;
            this.d = d;
            this.o = o;
            this.company = company;
            this.serif = font("fonts/CormorantGaramond-Medium.ttf");
            this.serifBold = font("fonts/CormorantGaramond-SemiBold.ttf");
            this.sans = font("fonts/Inter-Regular.ttf");
            this.sansBold = font("fonts/Inter-SemiBold.ttf");
            if (o.on(o.logo()) && company.getLogoFileId() != null) logo = image(company.getLogoFileId());
            // Columnas según las opciones; la descripción toma el espacio restante.
            float available = size.getWidth() - 2 * MARGIN;
            add("Código", 100f);
            if (o.on(o.photos())) add("Imagen", 90f);
            add("Descripción", 0f);
            if (o.on(o.measures())) add("Medidas", 120f);
            add("Cant.", 40f);
            add("Precio unitario", 82f);
            add("Total", 86f);
            float used = 0;
            for (float w : widths) used += w;
            widths.set(cols.indexOf("Descripción"), available - used);
        }

        void add(String c, float w) {
            cols.add(c);
            widths.add(w);
        }

        float w(String c) {
            return widths.get(cols.indexOf(c));
        }

        float x(String c) {
            float x = MARGIN;
            for (int i = 0; i < cols.indexOf(c); i++) x += widths.get(i);
            return x;
        }

        PDFont font(String path) throws IOException {
            try (InputStream in = new ClassPathResource(path).getInputStream()) {
                return PDType0Font.load(doc, in, true);
            }
        }

        void render() throws IOException {
            newPage();
            customerBlock();
            tableHeader();
            for (Line l : d.lines()) {
                Row row = buildRow(l);
                if (y - row.height < MARGIN + FOOTER_H) {
                    newPage();
                    tableHeader();
                }
                drawRow(row);
            }
            totals();
            if (!d.payments().isEmpty() && o.on(o.paymentHistory())) paymentHistory();
            conditions();
            cs.close();
            footers();
        }

        void newPage() throws IOException {
            if (cs != null) cs.close();
            PDPage page = new PDPage(size);
            doc.addPage(page);
            cs = new PDPageContentStream(doc, page);
            float top = size.getHeight() - MARGIN;
            if (d.draft()) watermark();
            if (logo != null) {
                float h = 46f, w = logo.getWidth() * (h / logo.getHeight());
                if (w > 200f) { w = 200f; h = logo.getHeight() * (w / logo.getWidth()); }
                cs.drawImage(logo, MARGIN, top - h, w, h);
            } else if (o.on(o.logo())) {
                text(serifBold, 30f, COFFEE, MARGIN, top - 26f, "BARBARO");
                spaced(sans, 7.5f, GRAY, MARGIN + 2f, top - 40f, "INTERIORISMO", 3.2f);
            } else {
                text(serifBold, 18f, COFFEE, MARGIN, top - 22f, safe(company.getTradeName()));
            }
            if (o.on(o.whatsapp()) && company.getPhone() != null) {
                text(sans, 8f, GRAY, MARGIN, top - 56f, "WhatsApp: " + safe(company.getPhone()));
            }
            float right = size.getWidth() - MARGIN;
            textRight(serif, 22f, COFFEE, right, top - 20f, d.title().toUpperCase(Locale.ROOT));
            textRight(sansBold, 9f, CHARCOAL, right, top - 36f, "Folio " + safe(d.folio()));
            textRight(sans, 8.5f, GRAY, right, top - 50f, "Fecha: " + DATE.format(d.date()));
            if (d.secondDate() != null) textRight(sans, 8.5f, GRAY, right, top - 62f, d.secondDateLabel() + ": " + DATE.format(d.secondDate()));
            line(MARGIN, top - HEADER_H + 18f, right, top - HEADER_H + 18f, BORDER, 0.8f);
            y = top - HEADER_H + 6f;
        }

        void watermark() throws IOException {
            cs.saveGraphicsState();
            PDExtendedGraphicsState gs = new PDExtendedGraphicsState();
            gs.setNonStrokingAlphaConstant(0.07f);
            cs.setGraphicsStateParameters(gs);
            cs.beginText();
            cs.setFont(sansBold, 110f);
            cs.setNonStrokingColor(COFFEE);
            cs.setTextMatrix(org.apache.pdfbox.util.Matrix.getRotateInstance(Math.toRadians(20), 190f, 140f));
            cs.showText("BORRADOR");
            cs.endText();
            cs.restoreGraphicsState();
        }

        void customerBlock() throws IOException {
            float x = MARGIN;
            label(x, y, "CLIENTE");
            text(serifBold, 15f, CHARCOAL, x, y - 16f, safe(d.customerName()));
            float yy = y - 30f;
            if (o.on(o.whatsapp()) && d.customerWhatsapp() != null) { text(sans, 8.5f, GRAY, x, yy, "WhatsApp: " + safe(d.customerWhatsapp())); yy -= 12f; }
            if (d.customerEmail() != null) { text(sans, 8.5f, GRAY, x, yy, "Correo: " + safe(d.customerEmail())); yy -= 12f; }
            float x2 = MARGIN + 380f;
            float ry = y;
            if (d.responsible() != null) {
                label(x2, ry, "ATENDIÓ");
                text(sans, 9f, CHARCOAL, x2, ry - 15f, safe(d.responsible()));
                ry -= 32f;
            }
            if (d.deliveryAddress() != null) {
                label(x2, ry, "ENTREGA");
                List<String> lines = wrap(safe(d.deliveryAddress()), sans, 8.5f, 380f);
                float ay = ry - 14f;
                for (String l : lines.subList(0, Math.min(2, lines.size()))) { text(sans, 8.5f, GRAY, x2, ay, l); ay -= 11f; }
            }
            y = Math.min(yy, y - 66f) - 10f;
        }

        void tableHeader() throws IOException {
            rect(MARGIN, y - TABLE_HEAD_H, size.getWidth() - 2 * MARGIN, TABLE_HEAD_H, IVORY);
            for (String c : cols) {
                boolean num = c.equals("Cant.") || c.equals("Precio unitario") || c.equals("Total");
                if (num) textRight(sansBold, 7.5f, COFFEE, x(c) + w(c) - 6f, y - 14f, c.toUpperCase(Locale.ROOT));
                else text(sansBold, 7.5f, COFFEE, x(c) + 6f, y - 14f, c.toUpperCase(Locale.ROOT));
            }
            y -= TABLE_HEAD_H;
        }

        record Row(Line line, List<String> code, List<String> desc, List<String> dims, PDImageXObject image, float height) {}

        Row buildRow(Line l) throws IOException {
            List<String> code = wrapCode(safe(l.code()), sansBold, 8f, w("Código") - 12f);
            float dw = w("Descripción") - 12f;
            List<String> desc = new ArrayList<>();
            if (o.on(o.category()) && l.category() != null && !l.category().isBlank()) desc.add("\u0002" + safe(l.category()));
            if (l.description() != null) desc.addAll(wrap(safe(l.description().trim()), sans, 7.8f, dw));
            for (String opt : l.options()) desc.addAll(wrap(safe(opt), sans, 7.5f, dw).stream().map(s -> "\u0001" + s).toList());
            if (o.on(o.materials()) && l.materials() != null) {
                desc.addAll(wrap("Materiales: " + safe(l.materials()), sans, 7.5f, dw).stream().map(s -> "\u0001" + s).toList());
            }
            if (o.on(o.manufacturingTime()) && l.manufacturingTime() != null) {
                desc.addAll(wrap("Tiempo de fabricación: " + safe(l.manufacturingTime()), sans, 7.5f, dw).stream().map(s -> "\u0001" + s).toList());
            }
            if (desc.size() > 22) { desc = new ArrayList<>(desc.subList(0, 21)); desc.add("…"); }
            List<String> dims = new ArrayList<>();
            if (o.on(o.measures())) {
                dims.addAll(wrap(safe(l.dimensions() == null ? "—" : l.dimensions()), sans, 7.5f, w("Medidas") - 12f));
                if (l.custom()) dims.add("\u0001Medida especial");
            }
            PDImageXObject img = o.on(o.photos()) && l.imageFileId() != null ? image(l.imageFileId()) : null;
            float textH = Math.max(Math.max(code.size() * 11f, desc.size() * 10.2f), dims.size() * 10f);
            float h = Math.max(textH, o.on(o.photos()) ? (img != null ? IMG_H : 12f) : 0f) + 16f;
            if (l.discount() != null && l.discount().signum() > 0) h = Math.max(h, 40f);
            return new Row(l, code, desc, dims, img, h);
        }

        void drawRow(Row r) throws IOException {
            float top = y - 10f;
            float ty = top - 3f;
            for (String c : r.code) { text(sansBold, 8f, CHARCOAL, x("Código") + 6f, ty, c); ty -= 11f; }
            if (o.on(o.photos())) {
                float x = x("Imagen");
                if (r.image != null) {
                    float w = IMG_W, h = IMG_H;
                    float ratio = (float) r.image.getWidth() / r.image.getHeight();
                    if (ratio > w / h) h = w / ratio; else w = h * ratio;
                    cs.drawImage(r.image, x + 6f + (IMG_W - w) / 2f, top - h + 4f, w, h);
                } else {
                    text(sans, 7f, BORDER.darker(), x + 6f, top - 3f, "Sin fotografía");
                }
            }
            ty = top - 3f;
            for (String dl : r.desc) {
                if (dl.startsWith("\u0002")) text(sansBold, 7.5f, TAUPE, x("Descripción") + 6f, ty, dl.substring(1).toUpperCase(Locale.ROOT));
                else if (dl.startsWith("\u0001")) text(sans, 7.5f, GRAY, x("Descripción") + 6f, ty, dl.substring(1));
                else text(sans, 7.8f, CHARCOAL, x("Descripción") + 6f, ty, dl);
                ty -= 10.2f;
            }
            if (o.on(o.measures())) {
                ty = top - 3f;
                for (String dm : r.dims) {
                    boolean note = dm.startsWith("\u0001");
                    text(note ? sansBold : sans, 7.5f, note ? TAUPE : GRAY, x("Medidas") + 6f, ty, note ? dm.substring(1) : dm);
                    ty -= 10f;
                }
            }
            textRight(sans, 8.5f, CHARCOAL, x("Cant.") + w("Cant.") - 6f, top - 3f, String.valueOf(r.line.quantity()));
            textRight(sans, 8.5f, CHARCOAL, x("Precio unitario") + w("Precio unitario") - 6f, top - 3f, money(r.line.unitPrice()));
            float tx = x("Total") + w("Total") - 6f;
            textRight(sansBold, 8.5f, CHARCOAL, tx, top - 3f, money(r.line.gross()));
            if (r.line.discount() != null && r.line.discount().signum() > 0) {
                textRight(sans, 7f, TAUPE, tx, top - 14f, "Desc. −" + money(r.line.discount()));
                textRight(sans, 7.5f, CHARCOAL, tx, top - 25f, money(r.line.net()));
            }
            y -= r.height;
            line(MARGIN, y, size.getWidth() - MARGIN, y, BORDER, 0.6f);
        }

        void totals() throws IOException {
            List<String[]> rows = new ArrayList<>();
            rows.add(new String[]{"Subtotal", money(d.productsSubtotal())});
            if (Money.nz(d.discounts()).signum() > 0) rows.add(new String[]{"Descuentos", "−" + money(d.discounts())});
            BigDecimal hidden = BigDecimal.ZERO;
            if (Money.nz(d.freight()).signum() > 0) {
                if (o.on(o.freight())) rows.add(new String[]{"Flete", money(d.freight())}); else hidden = hidden.add(d.freight());
            }
            if (Money.nz(d.packaging()).signum() > 0) {
                if (o.on(o.packaging())) rows.add(new String[]{"Emplaye", money(d.packaging())}); else hidden = hidden.add(d.packaging());
            }
            // Si se oculta el desglose, el importe se conserva en una sola línea para que el total cuadre.
            if (hidden.signum() > 0) rows.add(new String[]{"Cargos adicionales", money(hidden)});
            if (d.applyTax()) rows.add(new String[]{"IVA " + pct(d.taxRate()), money(d.tax())});
            float needed = rows.size() * 15f + 100f;
            if (y - needed < MARGIN + FOOTER_H) newPage();
            y -= 14f;
            float labelX = size.getWidth() - MARGIN - 250f, valueX = size.getWidth() - MARGIN - 6f;
            for (String[] r : rows) {
                text(sans, 8.5f, GRAY, labelX, y, r[0]);
                textRight(sans, 9f, CHARCOAL, valueX, y, r[1]);
                y -= 15f;
            }
            line(labelX, y + 8f, valueX + 6f, y + 8f, COFFEE, 0.8f);
            y -= 8f;
            text(serifBold, 14f, COFFEE, labelX, y, "Total");
            textRight(sansBold, 12f, COFFEE, valueX, y, money(d.total()) + " " + d.currency());
            y -= 18f;
            if (!d.applyTax()) {
                text(sans, 7.5f, GRAY, labelX, y, "Precios sin IVA.");
                y -= 12f;
            }
            if (d.paid() != null) {
                text(sans, 8.5f, GRAY, labelX, y, "Pagado");
                textRight(sansBold, 9f, CHARCOAL, valueX, y, money(d.paid()));
                y -= 13f;
                text(sans, 8.5f, GRAY, labelX, y, "Saldo");
                textRight(sansBold, 9f, COFFEE, valueX, y, money(d.balance()));
                y -= 13f;
            } else if (Money.nz(d.advanceRequired()).signum() > 0 && o.on(o.conditions())) {
                text(sans, 8.5f, GRAY, labelX, y, "Anticipo sugerido (" + pct(d.advancePercent()) + ")");
                textRight(sans, 9f, CHARCOAL, valueX, y, money(d.advanceRequired()));
                y -= 13f;
            }
        }

        void paymentHistory() throws IOException {
            boolean details = o.on(o.paymentDetails());
            float needed = 40f + d.payments().size() * 13f;
            y -= 10f;
            if (y - Math.min(needed, 120f) < MARGIN + FOOTER_H) newPage();
            text(serif, 15f, COFFEE, MARGIN, y, "Historial de pagos");
            y -= 16f;
            String[] heads = details ? new String[]{"Fecha", "Folio", "Forma de pago", "Referencia", "Importe", "Pagado", "Saldo"}
                    : new String[]{"Fecha", "Folio", "Importe", "Pagado", "Saldo"};
            float[] ws = details ? new float[]{110f, 90f, 100f, 160f, 90f, 90f, 90f} : new float[]{130f, 110f, 100f, 100f, 100f};
            rect(MARGIN, y - 16f, sum(ws), 16f, IVORY);
            float x = MARGIN;
            for (int i = 0; i < heads.length; i++) {
                boolean num = i >= heads.length - 3;
                if (num) textRight(sansBold, 7f, COFFEE, x + ws[i] - 6f, y - 11f, heads[i].toUpperCase(Locale.ROOT));
                else text(sansBold, 7f, COFFEE, x + 6f, y - 11f, heads[i].toUpperCase(Locale.ROOT));
                x += ws[i];
            }
            y -= 16f;
            for (PaymentLine p : d.payments()) {
                if (y - 14f < MARGIN + FOOTER_H) newPage();
                y -= 12f;
                List<String> vals = new ArrayList<>(List.of(DATE.format(p.date()), safe(p.folio())));
                if (details) {
                    vals.add(safe(p.method()));
                    vals.add(safe(p.reference() == null ? "—" : p.reference()));
                }
                vals.addAll(List.of(money(p.amount()), money(p.paidAfter()), money(p.balanceAfter())));
                x = MARGIN;
                for (int i = 0; i < vals.size(); i++) {
                    boolean num = i >= vals.size() - 3;
                    String v = vals.get(i);
                    if (num) textRight(sans, 8f, CHARCOAL, x + ws[i] - 6f, y, v);
                    else text(sans, 8f, CHARCOAL, x + 6f, y, truncate(v, sans, 8f, ws[i] - 12f));
                    x += ws[i];
                }
                line(MARGIN, y - 4f, MARGIN + sum(ws), y - 4f, BORDER, 0.4f);
            }
            y -= 8f;
        }

        void conditions() throws IOException {
            List<String[]> blocks = new ArrayList<>();
            if (o.on(o.notes()) && d.notes() != null) blocks.add(new String[]{"Observaciones", d.notes()});
            if (o.on(o.conditions())) {
                for (var t : d.terms()) blocks.add(new String[]{t.title(), t.body()});
                if (company.getQuotationFooterNote() != null) blocks.add(new String[]{"", company.getQuotationFooterNote()});
            }
            if (blocks.isEmpty()) return;
            float width = size.getWidth() - 2 * MARGIN;
            y -= 12f;
            if (y - 40f < MARGIN + FOOTER_H) newPage();
            text(serif, 15f, COFFEE, MARGIN, y, o.on(o.conditions()) ? "Condiciones de venta" : "Observaciones");
            y -= 16f;
            int n = 1;
            for (String[] b : blocks) {
                List<String> lines = wrap(safe(b[1]), sans, 8f, width - 20f);
                float h = (b[0].isEmpty() ? 0 : 12f) + lines.size() * 10.5f + 6f;
                if (y - h < MARGIN + FOOTER_H) newPage();
                if (!b[0].isEmpty()) {
                    text(sansBold, 8.5f, CHARCOAL, MARGIN, y, (b[0].equals("Observaciones") ? "" : (n++) + ". ") + safe(b[0]));
                    y -= 12f;
                }
                for (String l : lines) { text(sans, 8f, GRAY, MARGIN + (b[0].isEmpty() ? 0 : 12f), y, l); y -= 10.5f; }
                y -= 6f;
            }
        }

        void footers() throws IOException {
            int total = doc.getNumberOfPages();
            List<String> parts = new ArrayList<>();
            parts.add(company.getTradeName());
            if (o.on(o.whatsapp()) && company.getPhone() != null) parts.add("WhatsApp " + company.getPhone());
            if (company.getEmail() != null) parts.add(company.getEmail());
            if (company.getWebsite() != null) parts.add(company.getWebsite());
            String contact = String.join("   ·   ", parts.stream().filter(Objects::nonNull).map(this::safe).toList());
            for (int i = 0; i < total; i++) {
                PDPage p = doc.getPage(i);
                try (PDPageContentStream f = new PDPageContentStream(doc, p, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    float fy = MARGIN - 6f;
                    f.setStrokingColor(BORDER);
                    f.setLineWidth(0.6f);
                    f.moveTo(MARGIN, fy + 14f);
                    f.lineTo(size.getWidth() - MARGIN, fy + 14f);
                    f.stroke();
                    writeText(f, sans, 7f, GRAY, MARGIN, fy, contact);
                    String pg = "Página " + (i + 1) + " de " + total;
                    writeText(f, sans, 7f, GRAY, size.getWidth() - MARGIN - sans.getStringWidth(pg) / 1000f * 7f, fy, pg);
                }
            }
        }

        // ------------------------------------------------------------- utilidades
        PDImageXObject image(Long fileId) {
            if (imageCache.containsKey(fileId)) return imageCache.get(fileId);
            PDImageXObject img = null;
            try {
                byte[] bytes = files.contentForPdf(fileId);
                if (bytes != null) img = PDImageXObject.createFromByteArray(doc, bytes, "img-" + fileId);
            } catch (Exception e) {
                log.warn("Imagen {} no compatible con PDF: {}", fileId, e.getMessage());
            }
            imageCache.put(fileId, img);
            return img;
        }

        float sum(float[] a) {
            float s = 0;
            for (float v : a) s += v;
            return s;
        }

        String truncate(String s, PDFont f, float pt, float width) throws IOException {
            if (f.getStringWidth(s) / 1000f * pt <= width) return s;
            String t = s;
            while (t.length() > 1 && f.getStringWidth(t + "…") / 1000f * pt > width) t = t.substring(0, t.length() - 1);
            return t + "…";
        }

        void label(float x, float yy, String s) throws IOException {
            spaced(sansBold, 6.8f, TAUPE, x, yy, s, 1.2f);
        }

        void text(PDFont f, float sizePt, Color c, float x, float yy, String s) throws IOException {
            writeText(cs, f, sizePt, c, x, yy, s);
        }

        void textRight(PDFont f, float sizePt, Color c, float right, float yy, String s) throws IOException {
            float w = f.getStringWidth(s) / 1000f * sizePt;
            writeText(cs, f, sizePt, c, right - w, yy, s);
        }

        void spaced(PDFont f, float sizePt, Color c, float x, float yy, String s, float spacing) throws IOException {
            cs.beginText();
            cs.setFont(f, sizePt);
            cs.setNonStrokingColor(c);
            cs.setCharacterSpacing(spacing);
            cs.newLineAtOffset(x, yy);
            cs.showText(s);
            cs.setCharacterSpacing(0);
            cs.endText();
        }

        void writeText(PDPageContentStream s, PDFont f, float sizePt, Color c, float x, float yy, String t) throws IOException {
            s.beginText();
            s.setFont(f, sizePt);
            s.setNonStrokingColor(c);
            s.newLineAtOffset(x, yy);
            s.showText(t);
            s.endText();
        }

        void line(float x1, float y1, float x2, float y2, Color c, float w) throws IOException {
            cs.setStrokingColor(c);
            cs.setLineWidth(w);
            cs.moveTo(x1, y1);
            cs.lineTo(x2, y2);
            cs.stroke();
        }

        void rect(float x, float yy, float w, float h, Color c) throws IOException {
            cs.setNonStrokingColor(c);
            cs.addRect(x, yy, w, h);
            cs.fill();
        }

        /** Corta códigos en los guiones (SOF-001-3P) para no partir segmentos. */
        List<String> wrapCode(String code, PDFont f, float sizePt, float width) throws IOException {
            List<String> out = new ArrayList<>();
            StringBuilder line = new StringBuilder();
            for (String seg : code.split("-")) {
                String candidate = line.isEmpty() ? seg : line + "-" + seg;
                if (f.getStringWidth(candidate) / 1000f * sizePt <= width || line.isEmpty()) {
                    line = new StringBuilder(candidate);
                } else {
                    out.add(line + "-");
                    line = new StringBuilder(seg);
                }
            }
            if (!line.isEmpty()) out.add(line.toString());
            return out;
        }

        List<String> wrap(String text, PDFont f, float sizePt, float width) throws IOException {
            List<String> out = new ArrayList<>();
            if (text == null || text.isEmpty()) return out;
            for (String para : text.split("\\r?\\n")) {
                StringBuilder line = new StringBuilder();
                for (String word : para.split(" ")) {
                    String candidate = line.isEmpty() ? word : line + " " + word;
                    if (f.getStringWidth(candidate) / 1000f * sizePt <= width) {
                        line = new StringBuilder(candidate);
                    } else {
                        if (!line.isEmpty()) out.add(line.toString());
                        String w = word;
                        while (f.getStringWidth(w) / 1000f * sizePt > width && w.length() > 1) {
                            int cut = w.length() - 1;
                            while (cut > 1 && f.getStringWidth(w.substring(0, cut)) / 1000f * sizePt > width) cut--;
                            out.add(w.substring(0, cut));
                            w = w.substring(cut);
                        }
                        line = new StringBuilder(w);
                    }
                }
                if (!line.isEmpty()) out.add(line.toString());
            }
            return out;
        }

        /** Elimina caracteres de control y glifos que la fuente no contiene. */
        String safe(String s) {
            if (s == null) return "";
            StringBuilder b = new StringBuilder();
            s.codePoints().forEach(cp -> {
                if (cp == '\n') { b.append('\n'); return; }
                if (Character.isISOControl(cp)) return;
                try {
                    if (((PDType0Font) sans).hasGlyph(cp)) b.appendCodePoint(cp); else b.append('?');
                } catch (IOException e) {
                    b.append('?');
                }
            });
            return b.toString();
        }
    }

    static String methodName(PaymentEnums.Method m) {
        return switch (m) {
            case TRANSFER -> "Transferencia";
            case CASH -> "Efectivo";
            case CARD -> "Tarjeta";
            case CHECK -> "Cheque";
            case OTHER -> "Otro";
        };
    }

    static String clean(String folio) {
        return folio == null ? "documento" : folio.replaceAll("[^A-Za-z0-9]", "_");
    }

    public static String money(BigDecimal v) {
        DecimalFormat f = new DecimalFormat("$#,##0.00", new DecimalFormatSymbols(Locale.US));
        return f.format(v == null ? BigDecimal.ZERO : v);
    }

    static String pct(BigDecimal v) {
        return (v == null ? "0" : v.stripTrailingZeros().toPlainString()) + "%";
    }
}
