package com.barbaro.api.quotations;

import com.barbaro.api.files.FileService;
import com.barbaro.api.settings.CompanySettings;
import com.barbaro.api.settings.SettingsService;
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
import org.springframework.stereotype.Service;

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
 * Cotización comercial en PDF (Apache PDFBox, licencia Apache 2.0).
 * Columnas del documento de referencia: Artículo, Código, Imagen, Descripción, Medidas, Cantidad,
 * Precio unitario y Total. NUNCA incluye costos, proveedores, márgenes ni utilidades.
 */
@Service
public class QuotationPdfService {
    private static final Logger log = LoggerFactory.getLogger(QuotationPdfService.class);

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
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", new Locale("es", "MX"));

    private static final String[] COLS = {"Artículo", "Código", "Imagen", "Descripción", "Medidas", "Cant.", "Precio unitario", "Total"};
    private static final float[] WIDTHS = {100f, 92f, 90f, 205f, 92f, 38f, 76f, 77f};

    private final QuotationService quotations;
    private final QuotationItemRepository items;
    private final QuotationItemOptionRepository itemOptions;
    private final SettingsService settings;
    private final FileService files;

    public QuotationPdfService(QuotationService quotations, QuotationItemRepository items, QuotationItemOptionRepository itemOptions,
                               SettingsService settings, FileService files) {
        this.quotations = quotations;
        this.items = items;
        this.itemOptions = itemOptions;
        this.settings = settings;
        this.files = files;
    }

    public record Pdf(String fileName, byte[] content) {}

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public Pdf generate(Long quotationId) {
        Quotation q = quotations.find(quotationId);
        CompanySettings company = settings.entity();
        List<QuotationItem> list = items.findByQuotationIdOrderBySortOrderAscIdAsc(q.getId());
        Map<Long, List<QuotationItemOption>> opts = new HashMap<>();
        itemOptions.findByItemIdInOrderBySortOrderAscIdAsc(list.stream().map(QuotationItem::getId).toList())
                .forEach(o -> opts.computeIfAbsent(o.getItemId(), k -> new ArrayList<>()).add(o));
        try (PDDocument doc = new PDDocument()) {
            Renderer r = new Renderer(doc, q, company, quotations.terms(q));
            r.render(list, opts);
            PDDocumentInformation info = doc.getDocumentInformation();
            info.setTitle("Cotización " + q.getFolio());
            info.setAuthor(company.getTradeName());
            info.setCreator("Sistema administrativo BÁRBARO");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return new Pdf("Cotizacion_" + q.getFolio().replaceAll("[^A-Za-z0-9]", "_") + ".pdf", out.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo generar el PDF", e);
        }
    }

    // =====================================================================

    private final class Renderer {
        final PDDocument doc;
        final Quotation q;
        final CompanySettings company;
        final List<SettingsService.TermSnapshot> terms;
        final PDFont serif, serifBold, sans, sansBold;
        final PDRectangle size = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()); // horizontal
        final Map<Long, PDImageXObject> imageCache = new HashMap<>();
        PDImageXObject logo;
        PDPage page;
        PDPageContentStream cs;
        float y;

        Renderer(PDDocument doc, Quotation q, CompanySettings company, List<SettingsService.TermSnapshot> terms) throws IOException {
            this.doc = doc;
            this.q = q;
            this.company = company;
            this.terms = terms;
            this.serif = font("fonts/CormorantGaramond-Medium.ttf");
            this.serifBold = font("fonts/CormorantGaramond-SemiBold.ttf");
            this.sans = font("fonts/Inter-Regular.ttf");
            this.sansBold = font("fonts/Inter-SemiBold.ttf");
            if (company.getLogoFileId() != null) logo = image(company.getLogoFileId());
        }

        PDFont font(String path) throws IOException {
            try (InputStream in = new ClassPathResource(path).getInputStream()) {
                return PDType0Font.load(doc, in, true);
            }
        }

        void render(List<QuotationItem> list, Map<Long, List<QuotationItemOption>> opts) throws IOException {
            newPage(true);
            customerBlock();
            tableHeader();
            for (QuotationItem it : list) {
                Row row = buildRow(it, opts.getOrDefault(it.getId(), List.of()));
                if (y - row.height < MARGIN + FOOTER_H) {
                    newPage(false);
                    tableHeader();
                }
                drawRow(row);
            }
            totals();
            conditions();
            cs.close();
            footers();
        }

        // ------------------------------------------------------------- páginas
        void newPage(boolean first) throws IOException {
            if (cs != null) cs.close();
            page = new PDPage(size);
            doc.addPage(page);
            cs = new PDPageContentStream(doc, page);
            float top = size.getHeight() - MARGIN;
            if (q.getStatus() == Quotation.Status.DRAFT) watermark();
            // Logotipo o marca tipográfica
            if (logo != null) {
                float h = 46f, w = logo.getWidth() * (h / logo.getHeight());
                if (w > 200f) { w = 200f; h = logo.getHeight() * (w / logo.getWidth()); }
                cs.drawImage(logo, MARGIN, top - h, w, h);
            } else {
                text(serifBold, 30f, COFFEE, MARGIN, top - 26f, "BÁRBARO");
                spaced(sans, 7.5f, GRAY, MARGIN + 2f, top - 40f, "INTERIORISMO", 3.2f);
            }
            // Datos del documento
            float right = size.getWidth() - MARGIN;
            textRight(serif, 22f, COFFEE, right, top - 20f, "Cotización");
            textRight(sansBold, 9f, CHARCOAL, right, top - 36f, "Folio " + q.getFolio());
            textRight(sans, 8.5f, GRAY, right, top - 50f, "Fecha: " + DATE.format(q.getQuoteDate()));
            textRight(sans, 8.5f, GRAY, right, top - 62f, "Vigencia: " + DATE.format(q.getValidUntil()));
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
            text(serifBold, 15f, CHARCOAL, x, y - 16f, safe(q.getCustomerName()));
            float yy = y - 30f;
            if (q.getCustomerPhone() != null) { text(sans, 8.5f, GRAY, x, yy, "Teléfono: " + safe(q.getCustomerPhone())); yy -= 12f; }
            if (q.getCustomerEmail() != null) { text(sans, 8.5f, GRAY, x, yy, "Correo: " + safe(q.getCustomerEmail())); yy -= 12f; }
            float x2 = MARGIN + 380f;
            label(x2, y, "ATENDIÓ");
            text(sans, 9f, CHARCOAL, x2, y - 15f, safe(q.getResponsibleName()));
            if (q.getDeliveryAddress() != null) {
                label(x2, y - 32f, "ENTREGA");
                List<String> lines = wrap(safe(q.getDeliveryAddress()), sans, 8.5f, 380f);
                float ay = y - 46f;
                for (String l : lines.subList(0, Math.min(2, lines.size()))) { text(sans, 8.5f, GRAY, x2, ay, l); ay -= 11f; }
            }
            y = Math.min(yy, y - 66f) - 10f;
        }

        void tableHeader() throws IOException {
            float x = MARGIN;
            rect(MARGIN, y - TABLE_HEAD_H, size.getWidth() - 2 * MARGIN, TABLE_HEAD_H, IVORY);
            for (int i = 0; i < COLS.length; i++) {
                boolean num = i >= 5;
                if (num) textRight(sansBold, 7.5f, COFFEE, x + WIDTHS[i] - 6f, y - 14f, COLS[i].toUpperCase(Locale.ROOT));
                else text(sansBold, 7.5f, COFFEE, x + 6f, y - 14f, COLS[i].toUpperCase(Locale.ROOT));
                x += WIDTHS[i];
            }
            y -= TABLE_HEAD_H;
        }

        record Row(QuotationItem item, List<String> article, List<String> code, List<String> desc, List<String> dims,
                   PDImageXObject image, float height) {}

        Row buildRow(QuotationItem it, List<QuotationItemOption> opts) throws IOException {
            List<String> article = new ArrayList<>(wrap(safe(it.getProductName()), sansBold, 8.5f, WIDTHS[0] - 12f));
            article.addAll(wrap(safe(it.getCategoryName()), sans, 7.5f, WIDTHS[0] - 12f));
            List<String> code = wrapCode(safe(it.getConfigCode()), sans, 7.5f, WIDTHS[1] - 12f);
            StringBuilder d = new StringBuilder();
            if (it.getDescription() != null) d.append(it.getDescription().trim());
            List<String> optLines = new ArrayList<>();
            if (it.getSizeName() != null) optLines.add("Tamaño: " + it.getSizeName());
            for (QuotationItemOption o : opts) optLines.add(o.getAttributeName() + ": " + o.getOptionName());
            List<String> desc = new ArrayList<>(wrap(safe(d.toString()), sans, 7.8f, WIDTHS[3] - 12f));
            for (String ol : optLines) desc.addAll(wrap(safe(ol), sans, 7.5f, WIDTHS[3] - 12f).stream().map(s -> "\u0001" + s).toList());
            if (desc.size() > 22) { desc = new ArrayList<>(desc.subList(0, 21)); desc.add("…"); }
            List<String> dims = wrap(safe(it.getDimensionsText() == null ? "—" : it.getDimensionsText()), sans, 7.5f, WIDTHS[4] - 12f);
            PDImageXObject img = it.getImageFileId() == null ? null : image(it.getImageFileId());
            float textH = Math.max(Math.max(article.size() * 11f, code.size() * 10f), Math.max(desc.size() * 10.2f, dims.size() * 10f));
            float h = Math.max(textH, img != null ? IMG_H : 0f) + 16f;
            return new Row(it, article, code, desc, dims, img, h);
        }

        void drawRow(Row r) throws IOException {
            float x = MARGIN, top = y - 10f;
            float ty = top - 3f;
            for (int i = 0; i < r.article.size(); i++) {
                boolean name = i < wrapCount(r.item.getProductName(), sansBold, 8.5f, WIDTHS[0] - 12f);
                text(name ? sansBold : sans, name ? 8.5f : 7.5f, name ? CHARCOAL : GRAY, x + 6f, ty, r.article.get(i));
                ty -= 11f;
            }
            x += WIDTHS[0];
            ty = top - 3f;
            for (String c : r.code) { text(sans, 7.5f, CHARCOAL, x + 6f, ty, c); ty -= 10f; }
            x += WIDTHS[1];
            if (r.image != null) {
                float w = IMG_W, h = IMG_H;
                float ratio = (float) r.image.getWidth() / r.image.getHeight();
                if (ratio > w / h) h = w / ratio; else w = h * ratio;
                cs.drawImage(r.image, x + 6f + (IMG_W - w) / 2f, top - h + 4f, w, h);
            } else {
                text(sans, 7f, BORDER.darker(), x + 6f, top - 3f, "Sin fotografía");
            }
            x += WIDTHS[2];
            ty = top - 3f;
            for (String dl : r.desc) {
                boolean opt = dl.startsWith("\u0001");
                text(sans, opt ? 7.5f : 7.8f, opt ? GRAY : CHARCOAL, x + 6f, ty, opt ? dl.substring(1) : dl);
                ty -= 10.2f;
            }
            x += WIDTHS[3];
            ty = top - 3f;
            for (String dm : r.dims) { text(sans, 7.5f, GRAY, x + 6f, ty, dm); ty -= 10f; }
            x += WIDTHS[4];
            textRight(sans, 8.5f, CHARCOAL, x + WIDTHS[5] - 6f, top - 3f, String.valueOf(r.item.getQuantity()));
            x += WIDTHS[5];
            textRight(sans, 8.5f, CHARCOAL, x + WIDTHS[6] - 6f, top - 3f, money(r.item.getUnitPrice()));
            x += WIDTHS[6];
            textRight(sansBold, 8.5f, CHARCOAL, x + WIDTHS[7] - 6f, top - 3f, money(r.item.getGrossAmount()));
            if (r.item.getDiscountAmount().signum() > 0) {
                textRight(sans, 7f, TAUPE, x + WIDTHS[7] - 6f, top - 14f, "Desc. −" + money(r.item.getDiscountAmount()));
                textRight(sans, 7.5f, CHARCOAL, x + WIDTHS[7] - 6f, top - 25f, money(r.item.getNetAmount()));
            }
            y -= r.height;
            line(MARGIN, y, size.getWidth() - MARGIN, y, BORDER, 0.6f);
        }

        void totals() throws IOException {
            List<String[]> rows = new ArrayList<>();
            rows.add(new String[]{"Subtotal", money(q.getProductsSubtotal())});
            if (q.getLineDiscountsTotal().signum() > 0) rows.add(new String[]{"Descuentos por partida", "−" + money(q.getLineDiscountsTotal())});
            if (q.getGeneralDiscountAmount().signum() > 0) rows.add(new String[]{"Descuento general", "−" + money(q.getGeneralDiscountAmount())});
            if (q.getFreightAmount().signum() > 0) rows.add(new String[]{"Flete", money(q.getFreightAmount())});
            if (q.getPackagingAmount().signum() > 0) rows.add(new String[]{"Embalaje", money(q.getPackagingAmount())});
            rows.add(new String[]{"IVA " + pct(q.getTaxRate()), money(q.getTaxAmount())});
            float needed = rows.size() * 15f + 70f;
            if (y - needed < MARGIN + FOOTER_H) newPage(false);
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
            textRight(sansBold, 12f, COFFEE, valueX, y, money(q.getTotal()) + " " + q.getCurrency());
            y -= 18f;
            if (q.getAdvanceRequired().signum() > 0) {
                text(sans, 8.5f, GRAY, labelX, y, "Anticipo requerido (" + pct(q.getAdvancePercent()) + ")");
                textRight(sansBold, 9f, CHARCOAL, valueX, y, money(q.getAdvanceRequired()));
                y -= 13f;
                text(sans, 8.5f, GRAY, labelX, y, "Saldo a liquidar");
                textRight(sans, 9f, CHARCOAL, valueX, y, money(q.getBalanceAfterAdvance()));
                y -= 13f;
            }
        }

        void conditions() throws IOException {
            List<String[]> blocks = new ArrayList<>();
            if (q.getNotes() != null) blocks.add(new String[]{"Observaciones", q.getNotes()});
            for (SettingsService.TermSnapshot t : terms) blocks.add(new String[]{t.title(), t.body()});
            if (company.getQuotationFooterNote() != null) blocks.add(new String[]{"", company.getQuotationFooterNote()});
            if (blocks.isEmpty()) return;
            float width = size.getWidth() - 2 * MARGIN;
            y -= 12f;
            if (y - 40f < MARGIN + FOOTER_H) newPage(false);
            text(serif, 15f, COFFEE, MARGIN, y, "Condiciones de venta");
            y -= 16f;
            int n = 1;
            for (String[] b : blocks) {
                List<String> lines = wrap(safe(b[1]), sans, 8f, width - 20f);
                float h = (b[0].isEmpty() ? 0 : 12f) + lines.size() * 10.5f + 6f;
                if (y - h < MARGIN + FOOTER_H) newPage(false);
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
            String contact = String.join("   ·   ", java.util.stream.Stream.of(company.getTradeName(), company.getPhone(),
                    company.getEmail(), company.getWebsite()).filter(Objects::nonNull).map(this::safe).toList());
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

        int wrapCount(String s, PDFont f, float sizePt, float width) throws IOException {
            return wrap(safe(s), f, sizePt, width).size();
        }

        /** Corta códigos en los guiones (SOF-001-3P-…) para no partir segmentos. */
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
                        // palabra más larga que la columna: se corta por caracteres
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

    static String money(BigDecimal v) {
        DecimalFormatSymbols sym = new DecimalFormatSymbols(Locale.US);
        DecimalFormat f = new DecimalFormat("$#,##0.00", sym);
        return f.format(v == null ? BigDecimal.ZERO : v);
    }

    static String pct(BigDecimal v) {
        return (v == null ? "0" : v.stripTrailingZeros().toPlainString()) + "%";
    }

    static String date(LocalDate d) {
        return DATE.format(d);
    }
}
