package com.barbaro.api.quotations;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.BusinessClock;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.Money;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.customers.Customer;
import com.barbaro.api.customers.CustomerService;
import com.barbaro.api.documents.LineSnapshot;
import com.barbaro.api.documents.PdfOptions;
import com.barbaro.api.files.FileService;
import com.barbaro.api.materials.Material;
import com.barbaro.api.materials.MaterialRepository;
import com.barbaro.api.orders.Order;
import com.barbaro.api.orders.OrderRepository;
import com.barbaro.api.orders.OrderService;
import com.barbaro.api.pricing.PricingDtos;
import com.barbaro.api.pricing.PricingEngine;
import com.barbaro.api.pricing.PricingModel;
import com.barbaro.api.pricing.PricingService;
import com.barbaro.api.products.Dimensions;
import com.barbaro.api.products.Product;
import com.barbaro.api.products.ProductImage;
import com.barbaro.api.products.ProductImageRepository;
import com.barbaro.api.products.ProductMaterial;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import com.barbaro.api.settings.CompanySettings;
import com.barbaro.api.settings.DocumentSequenceService;
import com.barbaro.api.settings.SettingsService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.barbaro.api.quotations.QuotationDtos.*;

@Service
public class QuotationService {
    private static final Logger log = LoggerFactory.getLogger(QuotationService.class);
    public static final BigDecimal VAT_RATE = new BigDecimal("16");

    private static final Map<Quotation.Status, Set<Quotation.Status>> TRANSITIONS = Map.of(
            Quotation.Status.DRAFT, EnumSet.of(Quotation.Status.ISSUED, Quotation.Status.CANCELLED),
            Quotation.Status.ISSUED, EnumSet.of(Quotation.Status.SENT, Quotation.Status.ACCEPTED, Quotation.Status.REJECTED, Quotation.Status.EXPIRED, Quotation.Status.CANCELLED),
            Quotation.Status.SENT, EnumSet.of(Quotation.Status.ACCEPTED, Quotation.Status.REJECTED, Quotation.Status.EXPIRED, Quotation.Status.CANCELLED),
            Quotation.Status.ACCEPTED, EnumSet.of(Quotation.Status.CONVERTED, Quotation.Status.CANCELLED),
            Quotation.Status.REJECTED, EnumSet.noneOf(Quotation.Status.class),
            Quotation.Status.EXPIRED, EnumSet.noneOf(Quotation.Status.class),
            Quotation.Status.CONVERTED, EnumSet.noneOf(Quotation.Status.class),
            Quotation.Status.CANCELLED, EnumSet.noneOf(Quotation.Status.class));

    private final QuotationRepository quotations;
    private final QuotationItemRepository items;
    private final CustomerService customers;
    private final PricingService pricing;
    private final MaterialRepository materials;
    private final ProductImageRepository productImages;
    private final OrderService orderService;
    private final OrderRepository orders;
    private final SettingsService settings;
    private final DocumentSequenceService sequences;
    private final FileService files;
    private final AuditService audit;
    private final BusinessClock clock;
    private final ObjectMapper mapper;

    public QuotationService(QuotationRepository quotations, QuotationItemRepository items, CustomerService customers,
                            PricingService pricing, MaterialRepository materials, ProductImageRepository productImages,
                            OrderService orderService, OrderRepository orders, SettingsService settings,
                            DocumentSequenceService sequences, FileService files, AuditService audit, BusinessClock clock,
                            ObjectMapper mapper) {
        this.quotations = quotations;
        this.items = items;
        this.customers = customers;
        this.pricing = pricing;
        this.materials = materials;
        this.productImages = productImages;
        this.orderService = orderService;
        this.orders = orders;
        this.settings = settings;
        this.sequences = sequences;
        this.files = files;
        this.audit = audit;
        this.clock = clock;
        this.mapper = mapper;
    }

    // =================================================================== consulta

    @Transactional(readOnly = true)
    public PageResponse<QuotationListItem> list(String q, Long customerId, Set<Quotation.Status> statuses, LocalDate from, LocalDate to,
                                                Integer page, Integer size, String sort) {
        var pageable = Pagination.of(page, size, sort, Set.of("quoteDate", "folio", "total", "validUntil", "createdAt"), "createdAt,desc");
        boolean all = statuses == null || statuses.isEmpty();
        var result = quotations.search(Codes.like(q), customerId, all, all ? EnumSet.allOf(Quotation.Status.class) : statuses, from, to, pageable);
        List<Long> ids = result.getContent().stream().map(Quotation::getId).toList();
        Map<Long, Long> counts = items.findByQuotationIdIn(ids).stream().collect(Collectors.groupingBy(QuotationItem::getQuotationId, Collectors.counting()));
        Map<Long, Order> ordersByQ = new HashMap<>();
        for (Long id : ids) orders.findByQuotationId(id).ifPresent(o -> ordersByQ.put(id, o));
        return PageResponse.of(result, result.getContent().stream().map(x -> new QuotationListItem(x.getId(), x.getFolio(),
                x.getRevisionNumber(), x.getCustomerId(), x.getCustomerName(), x.getStatus().name(), x.getQuoteDate(), x.getValidUntil(),
                x.getResponsibleName(), x.getTotal(), counts.getOrDefault(x.getId(), 0L).intValue(),
                Optional.ofNullable(ordersByQ.get(x.getId())).map(Order::getId).orElse(null),
                Optional.ofNullable(ordersByQ.get(x.getId())).map(Order::getFolio).orElse(null), x.getCreatedAt())).toList());
    }

    @Transactional(readOnly = true)
    public QuotationDetail get(Long id) {
        return detail(find(id));
    }

    // =================================================================== alta / edición de borradores

    @Transactional
    public QuotationDetail create(QuotationRequest req) {
        Customer c = customers.find(req.customerId());
        if (!c.isActive()) throw ApiException.field("customerId", "El cliente está desactivado.");
        CompanySettings s = settings.entity();
        var me = CurrentUser.get();
        Quotation q = new Quotation();
        q.setFolio(sequences.next("QUOTATION"));
        q.setStatus(Quotation.Status.DRAFT);
        q.setQuoteDate(clock.today());
        q.setValidUntil(req.validUntil() != null ? req.validUntil() : clock.today().plusDays(s.getQuotationValidityDays()));
        q.setResponsibleId(me.id());
        q.setResponsibleName(me.fullName());
        setTax(q, req.applyTax() == null || req.applyTax());
        q.setAdvancePercent(req.advancePercent() != null ? req.advancePercent() : s.getAdvancePercent());
        q.setCurrency(s.getCurrency());
        q.setCreatedBy(me.id());
        snapshotCustomer(q, c);
        applyHeader(q, req);
        quotations.saveAndFlush(q);
        replaceItems(q, req.items() == null ? List.of() : req.items());
        audit.record("QUOTATION_CREATED", "QUOTATION", q.getId(), "Creó la cotización " + q.getFolio() + " para " + q.getCustomerName());
        return detail(q);
    }

    @Transactional
    public QuotationDetail update(Long id, QuotationRequest req) {
        Quotation q = quotations.findForUpdate(id).orElseThrow(() -> ApiException.notFound("La cotización"));
        requireDraft(q);
        if (req.version() != null && !req.version().equals(q.getVersion())) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Quotation.class, id);
        }
        Customer c = customers.find(req.customerId());
        if (!q.getCustomerId().equals(req.customerId()) && !c.isActive()) throw ApiException.field("customerId", "El cliente está desactivado.");
        snapshotCustomer(q, c);
        if (req.validUntil() != null) q.setValidUntil(req.validUntil());
        if (req.applyTax() != null) setTax(q, req.applyTax());
        if (req.advancePercent() != null) q.setAdvancePercent(req.advancePercent());
        applyHeader(q, req);
        if (req.items() != null) {
            replaceItems(q, req.items());
        } else {
            recalcTotals(q, items.findByQuotationIdOrderBySortOrderAscIdAsc(q.getId()));
        }
        audit.record("QUOTATION_UPDATED", "QUOTATION", id, "Modificó el borrador " + q.getFolio());
        return detail(q);
    }

    /** IVA por interruptor: se aplica la tasa configurada (16% por defecto) o ninguna. */
    private void setTax(Quotation q, boolean apply) {
        q.setApplyTax(apply);
        BigDecimal rate = settings.entity().getTaxRate();
        q.setTaxRate(apply ? (rate == null ? VAT_RATE : rate) : BigDecimal.ZERO);
    }

    private void applyHeader(Quotation q, QuotationRequest req) {
        if (q.getValidUntil().isBefore(q.getQuoteDate())) throw ApiException.field("validUntil", "La vigencia no puede ser anterior a la fecha de la cotización.");
        q.setDeliveryAddress(Codes.blankToNull(req.deliveryAddress()));
        q.setNotes(Codes.blankToNull(req.notes()));
        String gType = Codes.blankToNull(req.generalDiscountType());
        BigDecimal gValue = req.generalDiscountValue() == null ? BigDecimal.ZERO : req.generalDiscountValue();
        if (gValue.signum() > 0 && gType == null) throw ApiException.field("generalDiscountType", "Indica si el descuento es porcentaje o monto.");
        q.setGeneralDiscountType(gValue.signum() > 0 ? gType : null);
        q.setGeneralDiscountValue(gValue.signum() > 0 ? gValue : BigDecimal.ZERO);
    }

    private void snapshotCustomer(Quotation q, Customer c) {
        q.setCustomerId(c.getId());
        q.setCustomerName(c.displayName());
        q.setCustomerPhone(c.getWhatsapp());
        q.setCustomerEmail(c.getEmail());
        if (q.getDeliveryAddress() == null && c.getAddress() != null) {
            q.setDeliveryAddress(String.join(", ", java.util.stream.Stream.of(c.getAddress(), c.getCity(), c.getState(), c.getPostalCode())
                    .filter(Objects::nonNull).toList()));
        }
    }

    /**
     * Reemplaza las partidas del borrador. Las partidas existentes cuyo producto y medidas no cambiaron conservan
     * su precio guardado (los borradores sólo se recalculan con la acción explícita "Actualizar precios").
     */
    private void replaceItems(Quotation q, List<ItemRequest> reqs) {
        if (reqs.size() > 200) throw ApiException.field("items", "Una cotización admite como máximo 200 partidas.");
        Map<Long, QuotationItem> existing = items.findByQuotationIdOrderBySortOrderAscIdAsc(q.getId()).stream()
                .collect(Collectors.toMap(QuotationItem::getId, x -> x));
        List<QuotationItem> result = new ArrayList<>();
        int order = 1;
        boolean anyDiscount = false;
        for (ItemRequest r : reqs) {
            boolean hasDiscount = r.discountValue() != null && r.discountValue().signum() > 0;
            anyDiscount |= hasDiscount;
            String dType = hasDiscount ? Optional.ofNullable(r.discountType()).orElseThrow(() -> ApiException.field("items", "Indica el tipo de descuento de la partida.")) : null;
            QuotationItem prev = r.id() == null ? null : existing.get(r.id());
            if (r.id() != null && prev == null) throw ApiException.field("items", "Una partida no pertenece a esta cotización.");
            QuotationItem item;
            if (prev != null && prev.getProductId().equals(r.productId()) && sameDimensions(prev, r.customDimensions())
                    && Objects.equals(prev.getPricingOverrides(), overridesJson(r.overrides()))) {
                item = prev; // conserva precio, costo y snapshot
                if (prev.getQuantity() != r.quantity() && prev.getQuantity() > 0) {
                    BigDecimal factor = BigDecimal.valueOf(r.quantity()).divide(BigDecimal.valueOf(prev.getQuantity()), 10, RoundingMode.HALF_UP);
                    prev.setSeparateFreight(Money.money(prev.getSeparateFreight().multiply(factor)));
                    prev.setSeparatePackaging(Money.money(prev.getSeparatePackaging().multiply(factor)));
                }
            } else {
                item = priceNewItem(q, r, order);
            }
            item.setSortOrder(order++);
            item.setQuantity(r.quantity());
            item.setDiscountType(dType);
            item.setDiscountValue(hasDiscount ? r.discountValue() : BigDecimal.ZERO);
            if (r.description() != null && !r.description().isBlank()) item.setDescription(r.description().trim());
            applyLine(item);
            result.add(item);
        }
        if (anyDiscount) CurrentUser.require(Perms.QUOTATIONS_DISCOUNT);
        for (QuotationItem old : existing.values()) {
            if (!result.contains(old)) items.delete(old);
        }
        items.flush();
        items.saveAll(result);
        recalcTotals(q, result);
    }

    private static void applyLine(QuotationItem item) {
        var line = QuotationCalculator.line(item.getUnitPrice(), item.getQuantity(), item.getDiscountType(), item.getDiscountValue(), item.getUnitCost());
        item.setGrossAmount(line.gross());
        item.setDiscountAmount(line.discount());
        item.setNetAmount(line.net());
        item.setTotalCost(line.totalCost());
    }

    /** ¿Las medidas solicitadas coinciden con las guardadas en el snapshot (convertidas a la unidad del producto)? */
    private static boolean sameDimensions(QuotationItem prev, PricingDtos.CustomDimensionsRequest req) {
        LineSnapshot s = prev.getSnapshot();
        if (req == null) return s == null || !s.isCustomDimensions();
        if (s == null || !s.isCustomDimensions()) return false;
        String to = s.getDimensionUnit() == null ? "cm" : s.getDimensionUnit();
        String from = req.unit() == null ? to : req.unit();
        return same(PricingEngine.convert(req.length(), from, to, null), s.getRequestedLength())
                && same(PricingEngine.convert(req.width(), from, to, null), s.getRequestedWidth())
                && same(PricingEngine.convert(req.height(), from, to, null), s.getRequestedHeight())
                && same(PricingEngine.convert(req.diameter(), from, to, null), s.getRequestedDiameter());
    }

    private static boolean same(BigDecimal requested, BigDecimal stored) {
        BigDecimal a = requested == null || requested.signum() <= 0 ? null : requested.setScale(2, RoundingMode.HALF_UP);
        if (a == null || stored == null) return a == null && stored == null;
        return a.compareTo(stored) == 0;
    }

    /** Calcula con el motor y construye el snapshot histórico de la partida. */
    private QuotationItem priceNewItem(Quotation q, ItemRequest r, int position) {
        PricingService.Calculation c = pricing.compute(new PricingDtos.CalculateRequest(r.productId(), r.quantity(), null, null,
                q.isApplyTax(), r.customDimensions(), r.overrides() == null || r.overrides().isEmpty() ? null : r.overrides()));
        PricingModel.PricingResult res = c.result();
        Product p = c.product();
        if (!res.valid()) {
            String msg = res.errors().stream().map(PricingModel.Issue::message).collect(Collectors.joining(" "));
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PRICING_INCOMPLETE", "Partida " + position + " (" + p.getBaseCode() + "): " + msg);
        }
        QuotationItem it = new QuotationItem();
        it.setQuotationId(q.getId());
        it.setProductId(p.getId());
        it.setProductName(p.getBaseCode());
        it.setCategoryName(c.category() == null ? "" : c.category().getName());
        it.setBaseCode(p.getBaseCode());
        it.setConfigCode(p.getBaseCode());
        Long imageId = productImages.findByProductIdInAndMainTrue(List.of(p.getId())).stream().findFirst().map(ProductImage::getFileId).orElse(null);
        it.setImageFileId(imageId);
        it.setImageUrl(imageId == null ? null : Optional.ofNullable(files.dto(imageId)).map(FileService.FileDto::url).orElse(null));
        it.setUnitPrice(res.unitPrice());
        // Costo desconocido: no se guarda un costo parcial (la ganancia de la partida queda "no disponible").
        it.setUnitCost(res.costKnown() ? res.totalCost() : null);
        it.setSeparateFreight(res.separateFreight());
        it.setSeparatePackaging(res.separatePackaging());
        it.setPricingOverrides(overridesJson(r.overrides()));
        it.setPricingSnapshot(toJson(pricingSnapshot(res)));
        it.setDiscountValue(BigDecimal.ZERO);
        it.setGrossAmount(BigDecimal.ZERO);
        it.setNetAmount(BigDecimal.ZERO);
        it.setQuantity(res.quantity());
        it.setSnapshot(snapshot(p, c.composition(), res));
        if (r.overrides() != null && !r.overrides().isEmpty()) it.getSnapshot().setMaterialsText(materialsText(res));
        it.setDimensionsText(res.custom() == null ? Dimensions.of(p) : Dimensions.of(res.custom().requestedDimensions(), res.custom().unit()));
        return it;
    }

    private LineSnapshot snapshot(Product p, List<ProductMaterial> comp, PricingModel.PricingResult res) {
        LineSnapshot s = new LineSnapshot();
        s.setDimensionUnit(p.getDimensionUnit());
        s.setOriginalLength(p.getLength());
        s.setOriginalWidth(p.getWidth());
        s.setOriginalHeight(p.getHeight());
        s.setOriginalDiameter(p.getDiameter());
        s.setManufacturingTimeText(Dimensions.manufacturingTime(p));
        s.setMaterialsText(materialsText(comp));
        s.setCalculatedAt(clock.now());
        PricingModel.CustomResult cr = res.custom();
        if (cr != null) {
            s.setCustomDimensions(true);
            s.setDimensionUnit(cr.unit());
            s.setRequestedLength(round2(cr.requestedDimensions().length()));
            s.setRequestedWidth(round2(cr.requestedDimensions().width()));
            s.setRequestedHeight(round2(cr.requestedDimensions().height()));
            s.setRequestedDiameter(round2(cr.requestedDimensions().diameter()));
            s.setReferenceDimension(cr.referenceDimension().name());
            s.setOriginalMeasure(cr.originalMeasure());
            s.setRequestedMeasure(cr.requestedMeasure());
            s.setAdjustmentFactor(cr.factor());
            s.setAdjustmentMethod(cr.method().name());
            s.setReferenceCost(Money.internal(cr.referenceCost()));
            s.setReferenceCostSource(cr.source().name());
            s.setAdjustedCost(Money.internal(cr.adjustedCost()));
            s.setOriginalDimensionsText(Dimensions.of(p));
        }
        return s;
    }

    /**
     * Copia interna de los valores económicos usados al cotizar (protegida: sólo con COSTS_VIEW, nunca en el PDF).
     * Al convertir a pedido se copia tal cual: no se recalcula con precios nuevos.
     */
    private static Map<String, Object> pricingSnapshot(PricingModel.PricingResult res) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("steps", res.steps());
        m.put("quantityAtPricing", res.quantity());
        m.put("costMethod", res.costMethod());
        m.put("priceMethod", res.priceMethod());
        m.put("priceSource", res.priceSource());
        m.put("costKnown", res.costKnown());
        m.put("materials", res.materials());
        m.put("costItems", res.costItems());
        m.put("materialsCost", res.materialsCost());
        m.put("costItemsCost", res.costItemsCost());
        m.put("manufacturingCost", res.manufacturingCost());
        m.put("packagingCost", res.packagingCost());
        m.put("freightCost", res.freightCost());
        m.put("logisticsCost", res.logisticsCost());
        m.put("totalCost", res.totalCost());
        m.put("markupStrategy", res.markupStrategy());
        m.put("markupPercent", res.markupPercent());
        m.put("suggestedPrice", res.suggestedPrice());
        m.put("manualPrice", res.manualPrice());
        m.put("unitPrice", res.unitPrice());
        m.put("taxRate", res.taxRate());
        return m;
    }

    private String overridesJson(PricingDtos.LineOverrides o) {
        return o == null || o.isEmpty() ? null : toJson(o);
    }

    private PricingDtos.LineOverrides overrides(String json) {
        if (json == null) return null;
        try {
            return mapper.readValue(json, PricingDtos.LineOverrides.class);
        } catch (Exception e) {
            return null;
        }
    }

    /** Ventas ve la tela elegida y el modo de precio, no los costos capturados. */
    private static PricingDtos.LineOverrides visibleOverrides(PricingDtos.LineOverrides o, boolean costs) {
        if (o == null || costs) return o;
        List<PricingDtos.MaterialOverride> mats = o.materials() == null ? null : o.materials().stream()
                .filter(m -> m.replacementMaterialId() != null)
                .map(m -> new PricingDtos.MaterialOverride(m.materialId(), m.replacementMaterialId(), null)).toList();
        return new PricingDtos.LineOverrides(mats, null, o.customPriceMode(), o.specialUnitPrice());
    }

    private static String priceSource(String snapshotJson) {
        if (snapshotJson == null) return null;
        int i = snapshotJson.indexOf("\"priceSource\":\"");
        if (i < 0) return null;
        int start = i + 15, end = snapshotJson.indexOf('"', start);
        return end < 0 ? null : snapshotJson.substring(start, end);
    }

    private static String materialsText(PricingModel.PricingResult res) {
        String text = res.materials().stream().map(PricingModel.MaterialResult::name).distinct().collect(Collectors.joining(", "));
        return text.isEmpty() ? null : text.length() > 2000 ? text.substring(0, 1997) + "..." : text;
    }

    private String materialsText(List<ProductMaterial> comp) {
        if (comp.isEmpty()) return null;
        Map<Long, Material> mats = materials.findAllById(comp.stream().map(ProductMaterial::getMaterialId).toList()).stream()
                .collect(Collectors.toMap(Material::getId, Function.identity()));
        String text = comp.stream().map(pm -> mats.get(pm.getMaterialId())).filter(Objects::nonNull).map(Material::getName)
                .distinct().collect(Collectors.joining(", "));
        return text.length() > 2000 ? text.substring(0, 1997) + "..." : text;
    }

    private static BigDecimal round2(BigDecimal v) {
        return v == null ? null : v.setScale(2, RoundingMode.HALF_UP);
    }

    /** Flete y embalaje del documento = suma de los cargos por separado de los productos (no se capturan a mano). */
    private void recalcTotals(Quotation q, List<QuotationItem> list) {
        BigDecimal freight = list.stream().map(QuotationItem::getSeparateFreight).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal packaging = list.stream().map(QuotationItem::getSeparatePackaging).reduce(BigDecimal.ZERO, BigDecimal::add);
        CompanySettings s = settings.entity();
        var lines = list.stream().map(i -> new QuotationCalculator.LineResult(i.getGrossAmount(), i.getDiscountAmount(), i.getNetAmount(), i.getTotalCost())).toList();
        var t = QuotationCalculator.totals(lines, q.getGeneralDiscountType(), q.getGeneralDiscountValue(), freight, packaging,
                s.isFreightTaxable(), q.isApplyTax() ? q.getTaxRate() : BigDecimal.ZERO, q.getAdvancePercent());
        BigDecimal totalDiscount = t.lineDiscounts().add(t.generalDiscount());
        if (t.generalDiscount().signum() > 0) CurrentUser.require(Perms.QUOTATIONS_DISCOUNT);
        if (t.productsSubtotal().signum() > 0 && totalDiscount.signum() > 0) {
            BigDecimal pct = totalDiscount.multiply(Money.HUNDRED).divide(t.productsSubtotal(), 4, RoundingMode.HALF_UP);
            if (pct.compareTo(s.getMaxDiscountPercent()) > 0) {
                throw ApiException.field("generalDiscountValue", "El descuento total (" + pct.setScale(2, RoundingMode.HALF_UP).toPlainString()
                        + "%) supera el máximo permitido de " + s.getMaxDiscountPercent().stripTrailingZeros().toPlainString() + "%.");
            }
        }
        q.setProductsSubtotal(t.productsSubtotal());
        q.setLineDiscountsTotal(t.lineDiscounts());
        q.setGeneralDiscountAmount(t.generalDiscount());
        q.setFreightAmount(t.freight());
        q.setPackagingAmount(t.packaging());
        q.setTaxBase(t.taxBase());
        q.setTaxAmount(t.tax());
        q.setTotal(t.total());
        q.setAdvanceRequired(t.advance());
        q.setBalanceAfterAdvance(t.balance());
        q.setTotalCost(t.totalCost());
        quotations.saveAndFlush(q);
    }

    // =================================================================== acciones

    @Transactional
    public RefreshResult refreshPrices(Long id) {
        Quotation q = quotations.findForUpdate(id).orElseThrow(() -> ApiException.notFound("La cotización"));
        requireDraft(q);
        List<QuotationItem> old = items.findByQuotationIdOrderBySortOrderAscIdAsc(id);
        List<QuotationItem> priced = new ArrayList<>();
        int order = 1;
        for (QuotationItem src : old) {
            QuotationItem it = priceNewItem(q, new ItemRequest(null, src.getProductId(), src.getQuantity(), src.getDiscountType(),
                    src.getDiscountValue(), customRequest(src.getSnapshot()), null, overrides(src.getPricingOverrides())), order);
            it.setSortOrder(order++);
            it.setQuantity(src.getQuantity());
            it.setDiscountType(src.getDiscountType());
            it.setDiscountValue(src.getDiscountValue());
            it.setDescription(src.getDescription());
            applyLine(it);
            priced.add(it);
        }
        List<PriceChange> changes = new ArrayList<>();
        for (int i = 0; i < old.size(); i++) {
            BigDecimal b = old.get(i).getUnitPrice(), a = priced.get(i).getUnitPrice();
            if (b.compareTo(a) != 0) {
                changes.add(new PriceChange(old.get(i).getId(), old.get(i).getBaseCode(), b, a,
                        (a.compareTo(b) > 0 ? "Subió " : "Bajó ") + "$" + a.subtract(b).abs().toPlainString()));
            }
        }
        items.deleteAll(old);
        items.flush();
        items.saveAll(priced);
        recalcTotals(q, priced);
        audit.record("QUOTATION_PRICES_REFRESHED", "QUOTATION", id, "Actualizó precios del borrador " + q.getFolio()
                + (changes.isEmpty() ? " (sin cambios)" : " (" + changes.size() + " partidas cambiaron)"));
        return new RefreshResult(changes, detail(q));
    }

    private static PricingDtos.CustomDimensionsRequest customRequest(LineSnapshot s) {
        if (s == null || !s.isCustomDimensions()) return null;
        return new PricingDtos.CustomDimensionsRequest(s.getDimensionUnit(), s.getRequestedLength(), s.getRequestedWidth(),
                s.getRequestedHeight(), s.getRequestedDiameter());
    }

    @Transactional
    public QuotationDetail issue(Long id) {
        Quotation q = quotations.findForUpdate(id).orElseThrow(() -> ApiException.notFound("La cotización"));
        doIssue(q);
        return detail(q);
    }

    private void doIssue(Quotation q) {
        requireDraft(q);
        List<QuotationItem> list = items.findByQuotationIdOrderBySortOrderAscIdAsc(q.getId());
        if (list.isEmpty()) throw ApiException.business("Agrega al menos un producto antes de emitir la cotización.");
        if (q.getValidUntil().isBefore(clock.today())) throw ApiException.field("validUntil", "La vigencia ya pasó. Actualiza la fecha antes de emitir.");
        Customer c = customers.find(q.getCustomerId());
        if (!c.isActive()) throw ApiException.business("El cliente está desactivado.");
        snapshotCustomer(q, c);
        q.setTermsSnapshot(toJson(settings.currentTerms()));
        q.setStatus(Quotation.Status.ISSUED);
        q.setIssuedAt(clock.now());
        quotations.save(q);
        // Una revisión emitida sustituye a las versiones anteriores aún vigentes.
        if (q.getRootId() != null) {
            List<Quotation> family = new ArrayList<>(quotations.findByRootIdOrderByRevisionNumberAsc(q.getRootId()));
            quotations.findById(q.getRootId()).ifPresent(family::add);
            for (Quotation other : family) {
                if (other.getId().equals(q.getId())) continue;
                if (other.getStatus() == Quotation.Status.ISSUED || other.getStatus() == Quotation.Status.SENT) {
                    other.setStatus(Quotation.Status.CANCELLED);
                    other.setCancelledAt(clock.now());
                    other.setStatusReason("Sustituida por la revisión " + q.getFolio());
                    quotations.save(other);
                }
            }
        }
        audit.record("QUOTATION_ISSUED", "QUOTATION", q.getId(), "Emitió la cotización " + q.getFolio() + " por $" + q.getTotal().toPlainString());
    }

    @Transactional
    public QuotationDetail changeStatus(Long id, StatusRequest req) {
        Quotation q = quotations.findForUpdate(id).orElseThrow(() -> ApiException.notFound("La cotización"));
        Quotation.Status target = Quotation.Status.valueOf(req.status());
        if (target == Quotation.Status.ACCEPTED || target == Quotation.Status.REJECTED) CurrentUser.require(Perms.QUOTATIONS_ACCEPT);
        else CurrentUser.require(Perms.QUOTATIONS_SEND);
        if (!TRANSITIONS.get(q.getStatus()).contains(target)) {
            throw ApiException.business("INVALID_TRANSITION", "No es posible pasar la cotización de «" + statusName(q.getStatus())
                    + "» a «" + statusName(target) + "».");
        }
        if (target == Quotation.Status.ACCEPTED && q.getValidUntil().isBefore(clock.today())) {
            throw ApiException.business("La vigencia de la cotización terminó. Crea una revisión con precios actualizados.");
        }
        if (target == Quotation.Status.CANCELLED && (req.reason() == null || req.reason().isBlank())) {
            throw ApiException.field("reason", "Escribe el motivo de la cancelación.");
        }
        Quotation.Status before = q.getStatus();
        q.setStatus(target);
        q.setStatusReason(Codes.blankToNull(req.reason()));
        var now = clock.now();
        switch (target) {
            case SENT -> q.setSentAt(now);
            case ACCEPTED -> q.setAcceptedAt(now);
            case REJECTED -> q.setRejectedAt(now);
            case CANCELLED -> q.setCancelledAt(now);
            default -> {}
        }
        quotations.save(q);
        audit.record("QUOTATION_STATUS_CHANGED", "QUOTATION", id, "Cambió la cotización " + q.getFolio() + " de «"
                + statusName(before) + "» a «" + statusName(target) + "»", Map.of("status", before), Map.of("status", target));
        return detail(q);
    }

    @Transactional
    public QuotationDetail revision(Long id) {
        Quotation src = quotations.findForUpdate(id).orElseThrow(() -> ApiException.notFound("La cotización"));
        if (src.getStatus() == Quotation.Status.DRAFT) throw ApiException.business("Un borrador se puede editar directamente; no requiere revisión.");
        if (src.getStatus() == Quotation.Status.CONVERTED) throw ApiException.business("La cotización ya se convirtió en pedido.");
        Long rootId = src.getRootId() != null ? src.getRootId() : src.getId();
        Quotation root = find(rootId);
        int n = quotations.maxRevision(rootId) + 1;
        Quotation q = copyHeader(src);
        q.setFolio(root.getFolio() + "-R" + n);
        q.setRootId(rootId);
        q.setRevisionOfId(src.getId());
        q.setRevisionNumber(n);
        quotations.saveAndFlush(q);
        copyItems(src, q);
        recalcTotals(q, items.findByQuotationIdOrderBySortOrderAscIdAsc(q.getId()));
        audit.record("QUOTATION_REVISION_CREATED", "QUOTATION", q.getId(), "Creó la revisión " + q.getFolio() + " de " + src.getFolio());
        return detail(q);
    }

    @Transactional
    public QuotationDetail duplicate(Long id) {
        Quotation src = find(id);
        Quotation q = copyHeader(src);
        q.setFolio(sequences.next("QUOTATION"));
        quotations.saveAndFlush(q);
        copyItems(src, q);
        recalcTotals(q, items.findByQuotationIdOrderBySortOrderAscIdAsc(q.getId()));
        audit.record("QUOTATION_DUPLICATED", "QUOTATION", q.getId(), "Duplicó la cotización " + src.getFolio() + " como " + q.getFolio());
        return detail(q);
    }

    private Quotation copyHeader(Quotation src) {
        CompanySettings s = settings.entity();
        var me = CurrentUser.get();
        Quotation q = new Quotation();
        q.setStatus(Quotation.Status.DRAFT);
        q.setCustomerId(src.getCustomerId());
        q.setCustomerName(src.getCustomerName());
        q.setCustomerPhone(src.getCustomerPhone());
        q.setCustomerEmail(src.getCustomerEmail());
        q.setQuoteDate(clock.today());
        q.setValidUntil(clock.today().plusDays(s.getQuotationValidityDays()));
        q.setResponsibleId(me.id());
        q.setResponsibleName(me.fullName());
        q.setDeliveryAddress(src.getDeliveryAddress());
        q.setNotes(src.getNotes());
        q.setCurrency(src.getCurrency());
        q.setApplyTax(src.isApplyTax());
        q.setTaxRate(src.getTaxRate());
        q.setAdvancePercent(src.getAdvancePercent());
        q.setGeneralDiscountType(src.getGeneralDiscountType());
        q.setGeneralDiscountValue(src.getGeneralDiscountValue());
        q.setPdfOptions(src.getPdfOptions());
        q.setCreatedBy(me.id());
        return q;
    }

    private void copyItems(Quotation src, Quotation dst) {
        for (QuotationItem s : items.findByQuotationIdOrderBySortOrderAscIdAsc(src.getId())) {
            QuotationItem n = new QuotationItem();
            n.setQuotationId(dst.getId());
            n.setSortOrder(s.getSortOrder());
            n.setProductId(s.getProductId());
            n.setVariantId(s.getVariantId());
            n.setSizeId(s.getSizeId());
            n.setProductName(s.getProductName());
            n.setCategoryName(s.getCategoryName());
            n.setBaseCode(s.getBaseCode());
            n.setConfigCode(s.getConfigCode());
            n.setImageFileId(s.getImageFileId());
            n.setImageUrl(s.getImageUrl());
            n.setDescription(s.getDescription());
            n.setDimensionsText(s.getDimensionsText());
            n.setSizeName(s.getSizeName());
            n.setQuantity(s.getQuantity());
            n.setUnitPrice(s.getUnitPrice());
            n.setDiscountType(s.getDiscountType());
            n.setDiscountValue(s.getDiscountValue());
            n.setDiscountAmount(s.getDiscountAmount());
            n.setGrossAmount(s.getGrossAmount());
            n.setNetAmount(s.getNetAmount());
            n.setSeparateFreight(s.getSeparateFreight());
            n.setSeparatePackaging(s.getSeparatePackaging());
            n.setUnitCost(s.getUnitCost());
            n.setTotalCost(s.getTotalCost());
            n.setPricingSnapshot(s.getPricingSnapshot());
            n.setSnapshot(s.getSnapshot() == null ? new LineSnapshot() : s.getSnapshot().copy());
            items.save(n);
        }
    }

    /**
     * CONVERTIR EN PEDIDO: una sola operación autorizada que realiza las transiciones necesarias
     * (borrador → emitida → aceptada → convertida) y copia todo al pedido, en una transacción.
     * Idempotente: si ya existe el pedido lo devuelve sin crear otro (UNIQUE orders.quotation_id).
     * No exige anticipo.
     */
    @Transactional
    public ConvertResult convertToOrder(Long id) {
        Quotation q = quotations.findForUpdate(id).orElseThrow(() -> ApiException.notFound("La cotización"));
        Optional<Order> existing = orders.findByQuotationId(id);
        if (existing.isPresent()) return new ConvertResult(existing.get().getId(), existing.get().getFolio(), true);
        switch (q.getStatus()) {
            case DRAFT -> {
                CurrentUser.require(Perms.QUOTATIONS_SEND);
                doIssue(q);
                accept(q);
            }
            case ISSUED, SENT -> accept(q);
            case ACCEPTED -> {}
            default -> throw ApiException.business("INVALID_TRANSITION", "Una cotización «" + statusName(q.getStatus())
                    + "» no puede convertirse en pedido. Crea una revisión.");
        }
        Order o = orderService.createFromQuotation(q);
        q.setStatus(Quotation.Status.CONVERTED);
        quotations.save(q);
        audit.record("QUOTATION_CONVERTED", "QUOTATION", id, "Convirtió la cotización " + q.getFolio() + " en el pedido " + o.getFolio());
        return new ConvertResult(o.getId(), o.getFolio(), false);
    }

    private void accept(Quotation q) {
        if (q.getValidUntil().isBefore(clock.today())) {
            throw ApiException.business("La vigencia de la cotización terminó. Crea una revisión con precios actualizados.");
        }
        q.setStatus(Quotation.Status.ACCEPTED);
        q.setAcceptedAt(clock.now());
        quotations.save(q);
        audit.record("QUOTATION_STATUS_CHANGED", "QUOTATION", q.getId(), "Aceptó la cotización " + q.getFolio() + " al convertirla en pedido");
    }

    @Transactional
    public QuotationDetail updatePdfOptions(Long id, PdfOptions options) {
        Quotation q = find(id);
        q.setPdfOptions(options.toJson(mapper));
        quotations.save(q);
        return detail(q);
    }

    /** Marca como vencidas las cotizaciones emitidas/enviadas cuya vigencia terminó. */
    @Scheduled(cron = "0 15 0 * * *", zone = "America/Mexico_City")
    @Transactional
    public void expireOverdue() {
        int n = quotations.expireOverdue(clock.today(), clock.now());
        if (n > 0) log.info("{} cotizaciones marcadas como vencidas", n);
    }

    // =================================================================== apoyo

    public Quotation find(Long id) {
        return quotations.findById(id).orElseThrow(() -> ApiException.notFound("La cotización"));
    }

    private static void requireDraft(Quotation q) {
        if (q.getStatus() != Quotation.Status.DRAFT) {
            throw ApiException.business("QUOTATION_NOT_EDITABLE",
                    "La cotización " + q.getFolio() + " ya fue emitida y no puede modificarse. Crea una revisión para hacer cambios.");
        }
    }

    public List<SettingsService.TermSnapshot> terms(String snapshot) {
        if (snapshot == null) return settings.currentTerms();
        try {
            return mapper.readValue(snapshot, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    public static CustomLineDto customDto(LineSnapshot s, boolean costs, String requestedText) {
        if (s == null || !s.isCustomDimensions()) return null;
        return new CustomLineDto(s.getDimensionUnit(), s.getReferenceDimension(), s.getOriginalMeasure(), s.getRequestedMeasure(),
                s.getRequestedLength(), s.getRequestedWidth(), s.getRequestedHeight(), s.getRequestedDiameter(),
                s.getOriginalDimensionsText(), requestedText, costs ? s.getAdjustmentFactor() : null, s.getAdjustmentMethod(),
                costs ? s.getReferenceCostSource() : null, costs ? s.getReferenceCost() : null, costs ? s.getAdjustedCost() : null,
                s.getCalculatedAt());
    }

    public QuotationDetail detail(Quotation q) {
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW);
        boolean profits = CurrentUser.has(Perms.PROFITS_VIEW);
        List<QuotationItem> list = items.findByQuotationIdOrderBySortOrderAscIdAsc(q.getId());
        List<ItemDto> itemDtos = list.stream().map(i -> {
            LineSnapshot s = i.getSnapshot();
            return new ItemDto(i.getId(), i.getSortOrder(), i.getProductId(), i.getCategoryName(), i.getBaseCode(), i.getImageFileId(),
                    i.getImageUrl(), i.getDescription(), i.getDimensionsText(), s == null ? null : s.getMaterialsText(),
                    s == null ? null : s.getManufacturingTimeText(), s != null && s.isCustomDimensions(),
                    customDto(s, costs, i.getDimensionsText()), i.getQuantity(), i.getUnitPrice(), i.getDiscountType(), i.getDiscountValue(),
                    i.getDiscountAmount(), i.getGrossAmount(), i.getNetAmount(), i.getSeparateFreight(), i.getSeparatePackaging(),
                    costs ? i.getUnitCost() : null, costs ? i.getTotalCost() : null, costs ? steps(i.getPricingSnapshot()) : null,
                    visibleOverrides(overrides(i.getPricingOverrides()), costs), priceSource(i.getPricingSnapshot()), i.getUnitCost() != null);
        }).toList();
        boolean costsComplete = list.stream().allMatch(i -> i.getUnitCost() != null);
        Long rootId = q.getRootId() != null ? q.getRootId() : q.getId();
        List<RevisionRef> revs = new ArrayList<>();
        quotations.findById(rootId).ifPresent(r -> revs.add(new RevisionRef(r.getId(), r.getFolio(), r.getRevisionNumber(), r.getStatus().name())));
        quotations.findByRootIdOrderByRevisionNumberAsc(rootId).forEach(r -> revs.add(new RevisionRef(r.getId(), r.getFolio(), r.getRevisionNumber(), r.getStatus().name())));
        Order order = orders.findByQuotationId(q.getId()).orElse(null);
        BigDecimal profit = profits && costsComplete ? q.getTaxBase().subtract(q.getFreightAmount()).subtract(q.getPackagingAmount()).subtract(q.getTotalCost()) : null;
        return new QuotationDetail(q.getId(), q.getFolio(), q.getRootId(), q.getRevisionOfId(), q.getRevisionNumber(),
                new CustomerRef(q.getCustomerId(), q.getCustomerName(), q.getCustomerPhone(), q.getCustomerEmail()),
                q.getStatus().name(), q.getQuoteDate(), q.getValidUntil(), q.getResponsibleId(), q.getResponsibleName(),
                q.getDeliveryAddress(), q.getNotes(), terms(q.getTermsSnapshot()), q.getCurrency(), q.isApplyTax(), q.getTaxRate(),
                q.getAdvancePercent(), q.getGeneralDiscountType(), q.getGeneralDiscountValue(), q.getFreightAmount(), q.getPackagingAmount(),
                q.getProductsSubtotal(), q.getLineDiscountsTotal(), q.getGeneralDiscountAmount(), q.getTaxBase(), q.getTaxAmount(),
                q.getTotal(), q.getAdvanceRequired(), q.getBalanceAfterAdvance(), costs ? q.getTotalCost() : null, profit,
                itemDtos, order == null ? null : order.getId(), order == null ? null : order.getFolio(), revs,
                allowedActions(q, order != null), PdfOptions.parse(mapper, q.getPdfOptions()), q.getIssuedAt(), q.getSentAt(),
                q.getAcceptedAt(), q.getRejectedAt(), q.getCancelledAt(), q.getStatusReason(), q.getCreatedAt(), q.getUpdatedAt(),
                q.getVersion());
    }

    private List<String> allowedActions(Quotation q, boolean hasOrder) {
        List<String> a = new ArrayList<>();
        a.add("DOWNLOAD_PDF");
        if (CurrentUser.has(Perms.QUOTATIONS_CREATE)) a.add("DUPLICATE");
        if (hasOrder) {
            a.add("VIEW_ORDER");
            return a;
        }
        boolean canConvert = CurrentUser.has(Perms.QUOTATIONS_ACCEPT);
        switch (q.getStatus()) {
            case DRAFT -> {
                if (CurrentUser.has(Perms.QUOTATIONS_UPDATE)) { a.add("EDIT"); a.add("REFRESH_PRICES"); }
                if (CurrentUser.has(Perms.QUOTATIONS_SEND)) { a.add("ISSUE"); a.add("CANCEL"); }
                if (canConvert && CurrentUser.has(Perms.QUOTATIONS_SEND)) a.add("CONVERT");
            }
            case ISSUED, SENT -> {
                if (CurrentUser.has(Perms.QUOTATIONS_SEND)) {
                    if (q.getStatus() == Quotation.Status.ISSUED) a.add("MARK_SENT");
                    a.add("CANCEL");
                }
                if (canConvert) { a.add("ACCEPT"); a.add("REJECT"); a.add("CONVERT"); }
                if (CurrentUser.has(Perms.QUOTATIONS_CREATE)) a.add("REVISION");
            }
            case ACCEPTED -> {
                if (canConvert) a.add("CONVERT");
                if (CurrentUser.has(Perms.QUOTATIONS_SEND)) a.add("CANCEL");
                if (CurrentUser.has(Perms.QUOTATIONS_CREATE)) a.add("REVISION");
            }
            case REJECTED, EXPIRED, CANCELLED -> {
                if (CurrentUser.has(Perms.QUOTATIONS_CREATE)) a.add("REVISION");
            }
            default -> {}
        }
        return a;
    }

    private List<PricingModel.Step> steps(String json) {
        if (json == null) return List.of();
        try {
            Map<String, Object> m = mapper.readValue(json, new TypeReference<>() {});
            return mapper.convertValue(m.get("steps"), new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private String toJson(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String statusName(Quotation.Status s) {
        return switch (s) {
            case DRAFT -> "Borrador";
            case ISSUED -> "Emitida";
            case SENT -> "Enviada";
            case ACCEPTED -> "Aceptada";
            case REJECTED -> "Rechazada";
            case EXPIRED -> "Vencida";
            case CONVERTED -> "Convertida en pedido";
            case CANCELLED -> "Cancelada";
        };
    }
}
