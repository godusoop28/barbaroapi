package com.barbaro.api.orders;

import com.barbaro.api.audit.AuditLog;
import com.barbaro.api.audit.AuditLogRepository;
import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.BusinessClock;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.Money;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.payments.BalanceCalculator;
import com.barbaro.api.documents.LineSnapshot;
import com.barbaro.api.documents.PdfOptions;
import com.barbaro.api.quotations.*;
import com.barbaro.api.settings.SettingsService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import com.barbaro.api.settings.DocumentSequenceService;
import com.barbaro.api.suppliers.Supplier;
import com.barbaro.api.suppliers.SupplierRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.barbaro.api.orders.OrderDtos.*;

@Service
public class OrderService {
    private static final Map<Order.Status, Set<Order.Status>> TRANSITIONS = Map.of(
            Order.Status.PENDING_CONFIRMATION, EnumSet.of(Order.Status.CONFIRMED, Order.Status.CANCELLED),
            Order.Status.CONFIRMED, EnumSet.of(Order.Status.IN_PRODUCTION, Order.Status.CANCELLED),
            Order.Status.IN_PRODUCTION, EnumSet.of(Order.Status.READY_FOR_DELIVERY, Order.Status.CANCELLED),
            Order.Status.READY_FOR_DELIVERY, EnumSet.of(Order.Status.DELIVERED, Order.Status.IN_PRODUCTION),
            Order.Status.DELIVERED, EnumSet.noneOf(Order.Status.class),
            Order.Status.CANCELLED, EnumSet.noneOf(Order.Status.class));

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final OrderSupplierRepository assignments;
    private final QuotationRepository quotations;
    private final QuotationItemRepository quotationItems;
    private final QuotationItemOptionRepository itemOptions;
    private final SettingsService settings;
    private final ObjectMapper mapper;
    private final SupplierRepository suppliers;
    private final DocumentSequenceService sequences;
    private final AuditService audit;
    private final AuditLogRepository auditLogs;
    private final BusinessClock clock;
    private final QuotationItemComponentRepository quotationComponents;
    private final OrderItemComponentRepository components;

    public OrderService(OrderRepository orders, OrderItemRepository items, OrderSupplierRepository assignments,
                        QuotationRepository quotations, QuotationItemRepository quotationItems,
                        QuotationItemOptionRepository itemOptions, SupplierRepository suppliers, DocumentSequenceService sequences,
                        AuditService audit, AuditLogRepository auditLogs, BusinessClock clock, SettingsService settings,
                        ObjectMapper mapper, QuotationItemComponentRepository quotationComponents,
                        OrderItemComponentRepository components) {
        this.quotationComponents = quotationComponents;
        this.components = components;
        this.orders = orders;
        this.items = items;
        this.assignments = assignments;
        this.quotations = quotations;
        this.quotationItems = quotationItems;
        this.itemOptions = itemOptions;
        this.suppliers = suppliers;
        this.sequences = sequences;
        this.audit = audit;
        this.auditLogs = auditLogs;
        this.clock = clock;
        this.settings = settings;
        this.mapper = mapper;
    }

    // =================================================================== creación desde cotización

    /** Debe llamarse con la cotización bloqueada (FOR UPDATE). La restricción UNIQUE(quotation_id) evita duplicados. */
    @Transactional
    public Order createFromQuotation(Quotation q) {
        if (orders.findByQuotationId(q.getId()).isPresent()) {
            throw ApiException.conflict("Esta cotización ya fue convertida en pedido.");
        }
        Order o = new Order();
        o.setFolio(sequences.next("ORDER"));
        o.setQuotationId(q.getId());
        o.setCustomerId(q.getCustomerId());
        o.setCustomerName(q.getCustomerName());
        o.setCustomerPhone(q.getCustomerPhone());
        o.setCustomerEmail(q.getCustomerEmail());
        o.setDeliveryAddress(q.getDeliveryAddress());
        o.setCurrency(q.getCurrency());
        o.setSubtotal(q.getTaxBase());
        o.setTaxAmount(q.getTaxAmount());
        o.setTotal(q.getTotal());
        o.setAdvanceRequired(q.getAdvanceRequired());
        o.setTotalPaid(Money.zero());
        o.setBalance(q.getTotal());
        o.setEstimatedCost(q.getTotalCost());
        o.setProductsSubtotal(q.getProductsSubtotal());
        o.setDiscountAmount(q.getLineDiscountsTotal().add(q.getGeneralDiscountAmount()));
        o.setFreightAmount(q.getFreightAmount());
        o.setPackagingAmount(q.getPackagingAmount());
        o.setTaxBase(q.getTaxBase());
        o.setApplyTax(q.isApplyTax());
        o.setTaxRate(q.getTaxRate());
        o.setAdvancePercent(q.getAdvancePercent());
        o.setTermsSnapshot(q.getTermsSnapshot());
        o.setQuotationNotes(q.getNotes());
        o.setPdfOptions(q.getPdfOptions());
        o.setCreatedBy(CurrentUser.id());
        orders.saveAndFlush(o);

        List<QuotationItem> qItems = quotationItems.findByQuotationIdOrderBySortOrderAscIdAsc(q.getId());
        Map<Long, List<QuotationItemOption>> opts = itemOptions.findByItemIdInOrderBySortOrderAscIdAsc(qItems.stream().map(QuotationItem::getId).toList())
                .stream().collect(Collectors.groupingBy(QuotationItemOption::getItemId));
        int order = 1;
        for (QuotationItem qi : qItems) {
            OrderItem oi = new OrderItem();
            oi.setOrderId(o.getId());
            oi.setQuotationItemId(qi.getId());
            oi.setSortOrder(order++);
            oi.setProductId(qi.getProductId());
            oi.setProductName(qi.getProductName());
            oi.setBaseCode(qi.getBaseCode());
            oi.setConfigCode(qi.getConfigCode());
            oi.setDescription(qi.getDescription());
            String optionsText = opts.getOrDefault(qi.getId(), List.of()).stream()
                    .map(x -> x.getAttributeName() + ": " + x.getOptionName()).collect(Collectors.joining(" · "));
            if (qi.getSizeName() != null) optionsText = "Tamaño: " + qi.getSizeName() + (optionsText.isEmpty() ? "" : " · " + optionsText);
            oi.setOptionsText(optionsText.isEmpty() ? null : optionsText);
            oi.setDimensionsText(qi.getDimensionsText());
            oi.setImageUrl(qi.getImageUrl());
            oi.setQuantity(qi.getQuantity());
            oi.setUnitPrice(qi.getUnitPrice());
            oi.setNetAmount(qi.getNetAmount());
            oi.setUnitCost(qi.getUnitCost());
            oi.setCategoryName(qi.getCategoryName());
            oi.setImageFileId(qi.getImageFileId());
            oi.setGrossAmount(qi.getGrossAmount());
            oi.setDiscountAmount(qi.getDiscountAmount());
            oi.setSnapshot(qi.getSnapshot() == null ? new LineSnapshot() : qi.getSnapshot().copy());
            items.saveAndFlush(oi);
            // Configuración histórica completa (tela, madera, mano de obra fija, flete/emplaye) sin recalcular.
            for (QuotationItemComponent c : quotationComponents.findByItemIdOrderBySortOrderAscIdAsc(qi.getId())) {
                OrderItemComponent x = new OrderItemComponent();
                x.copyFrom(c);
                x.setOrderItemId(oi.getId());
                components.save(x);
            }
        }
        audit.record("ORDER_CREATED", "ORDER", o.getId(), "Creó el pedido " + o.getFolio() + " a partir de la cotización " + q.getFolio());
        return o;
    }

    // =================================================================== consulta

    @Transactional(readOnly = true)
    public PageResponse<OrderListItem> list(String q, Long customerId, Set<Order.Status> statuses, Set<Order.FinancialStatus> financial,
                                            LocalDate from, LocalDate to, Long supplierId, Integer page, Integer size, String sort) {
        var pageable = Pagination.of(page, size, sort, Set.of("createdAt", "folio", "total", "estimatedDelivery", "balance"), "createdAt,desc");
        Instant f = from == null ? null : clock.startOfDay(from);
        Instant t = to == null ? null : clock.startOfDay(to.plusDays(1));
        boolean allS = statuses == null || statuses.isEmpty();
        boolean allF = financial == null || financial.isEmpty();
        var result = orders.search(Codes.like(q), customerId, allS, allS ? EnumSet.allOf(Order.Status.class) : statuses,
                allF, allF ? EnumSet.allOf(Order.FinancialStatus.class) : financial, f, t, supplierId, pageable);
        Map<Long, String> qFolios = quotations.findAllById(result.getContent().stream().map(Order::getQuotationId).toList())
                .stream().collect(Collectors.toMap(Quotation::getId, Quotation::getFolio));
        return PageResponse.of(result, result.getContent().stream().map(o -> toListItem(o, qFolios.get(o.getQuotationId()))).toList());
    }

    public static OrderListItem toListItem(Order o, String quotationFolio) {
        boolean money = CurrentUser.has(Perms.CUSTOMER_PAYMENTS_VIEW);
        return new OrderListItem(o.getId(), o.getFolio(), o.getQuotationId(), quotationFolio, o.getCustomerId(), o.getCustomerName(),
                o.getStatus().name(), o.getFinancialStatus().name(), o.getTotal(), o.getAdvanceRequired(),
                money ? o.getTotalPaid() : null, money ? o.getBalance() : null,
                money ? BalanceCalculator.advancePending(o.getAdvanceRequired(), o.getTotalPaid()) : null,
                o.getEstimatedDelivery(), o.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public OrderDetail get(Long id) {
        return detail(find(id));
    }

    // =================================================================== edición y estados

    @Transactional
    public OrderDetail update(Long id, OrderUpdateRequest req) {
        Order o = find(id);
        if (req.version() != null && !req.version().equals(o.getVersion())) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Order.class, id);
        }
        if (o.getStatus() == Order.Status.CANCELLED) throw ApiException.business("El pedido está cancelado.");
        // Los importes del pedido NO se editan: provienen de la cotización aceptada (snapshot).
        o.setEstimatedDelivery(req.estimatedDelivery());
        o.setDeliveryAddress(Codes.blankToNull(req.deliveryAddress()));
        o.setNotes(Codes.blankToNull(req.notes()));
        orders.save(o);
        audit.record("ORDER_UPDATED", "ORDER", id, "Actualizó datos de entrega del pedido " + o.getFolio());
        return detail(o);
    }

    @Transactional
    public OrderDetail changeStatus(Long id, OrderStatusRequest req) {
        Order o = orders.findForUpdate(id).orElseThrow(() -> ApiException.notFound("El pedido"));
        Order.Status target = Order.Status.valueOf(req.status());
        if (!TRANSITIONS.get(o.getStatus()).contains(target)) {
            throw ApiException.business("INVALID_TRANSITION", "No es posible pasar el pedido de «" + statusName(o.getStatus())
                    + "» a «" + statusName(target) + "».");
        }
        if (target == Order.Status.CANCELLED && (req.reason() == null || req.reason().isBlank())) {
            throw ApiException.field("reason", "Escribe el motivo de la cancelación.");
        }
        Order.Status before = o.getStatus();
        o.setStatus(target);
        Instant now = clock.now();
        switch (target) {
            case CONFIRMED -> o.setConfirmedAt(now);
            case DELIVERED -> o.setDeliveredAt(now);
            case CANCELLED -> {
                o.setCancelledAt(now);
                o.setCancelReason(req.reason().trim());
            }
            default -> {}
        }
        orders.save(o);
        audit.record("ORDER_STATUS_CHANGED", "ORDER", id, "Cambió el pedido " + o.getFolio() + " de «" + statusName(before)
                + "» a «" + statusName(target) + "»" + (req.reason() != null && !req.reason().isBlank() ? ": " + req.reason().trim() : ""),
                Map.of("status", before), Map.of("status", target));
        return detail(o);
    }

    // =================================================================== proveedores del pedido

    @Transactional(readOnly = true)
    public List<AssignmentDto> listAssignments(Long orderId) {
        find(orderId);
        return assignmentDtos(assignments.findByOrderIdOrderByIdAsc(orderId));
    }

    @Transactional
    public AssignmentDto createAssignment(Long orderId, AssignmentRequest req) {
        Order o = find(orderId);
        if (o.getStatus() == Order.Status.CANCELLED) throw ApiException.business("El pedido está cancelado.");
        Supplier s = suppliers.findById(req.supplierId()).orElseThrow(() -> ApiException.field("supplierId", "El proveedor no existe."));
        OrderSupplier a = new OrderSupplier();
        a.setOrderId(orderId);
        a.setSupplierId(s.getId());
        a.setCreatedBy(CurrentUser.id());
        applyAssignment(a, req, o);
        a.setTotalPaid(Money.zero());
        a.setBalance(Money.money(a.getAgreedCost()));
        assignments.save(a);
        audit.record("ORDER_SUPPLIER_ASSIGNED", "ORDER", orderId, "Asignó al proveedor " + s.getTradeName() + " al pedido " + o.getFolio()
                + " con costo acordado de $" + Money.money(a.getAgreedCost()).toPlainString());
        return assignmentDtos(List.of(a)).get(0);
    }

    @Transactional
    public AssignmentDto updateAssignment(Long orderId, Long assignmentId, AssignmentRequest req) {
        Order o = find(orderId);
        OrderSupplier a = assignments.findForUpdate(assignmentId).filter(x -> x.getOrderId().equals(orderId))
                .orElseThrow(() -> ApiException.notFound("La asignación del proveedor"));
        if (req.version() != null && !req.version().equals(a.getVersion())) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(OrderSupplier.class, assignmentId);
        }
        if (!a.getSupplierId().equals(req.supplierId())) {
            throw ApiException.field("supplierId", "No se puede cambiar el proveedor de una asignación; crea una nueva.");
        }
        BigDecimal before = a.getAgreedCost();
        applyAssignment(a, req, o);
        if (a.getAgreedCost().compareTo(a.getTotalPaid()) < 0) {
            throw ApiException.field("agreedCost", "El costo acordado no puede ser menor a lo ya pagado ($" + a.getTotalPaid().toPlainString() + ").");
        }
        a.setBalance(BalanceCalculator.balance(a.getAgreedCost(), a.getTotalPaid()));
        assignments.save(a);
        audit.record("ORDER_SUPPLIER_UPDATED", "ORDER", orderId, "Modificó la asignación del proveedor en el pedido " + o.getFolio(),
                Map.of("agreedCost", before), Map.of("agreedCost", a.getAgreedCost()));
        return assignmentDtos(List.of(a)).get(0);
    }

    private void applyAssignment(OrderSupplier a, AssignmentRequest req, Order o) {
        BigDecimal agreed = Money.money(req.agreedCost());
        BigDecimal advance = Money.money(req.advanceRequired());
        if (advance.compareTo(agreed) > 0) throw ApiException.field("advanceRequired", "El anticipo no puede ser mayor al costo acordado.");
        Set<Long> validItems = items.findByOrderIdOrderBySortOrderAscIdAsc(o.getId()).stream().map(OrderItem::getId).collect(Collectors.toSet());
        Set<Long> itemIds = req.itemIds() == null ? Set.of() : req.itemIds();
        if (!validItems.containsAll(itemIds)) throw ApiException.field("itemIds", "Alguna partida no pertenece al pedido.");
        a.setDescription(req.description().trim());
        a.setAgreedCost(agreed);
        a.setAdvanceRequired(advance);
        a.setEstimatedDelivery(req.estimatedDelivery());
        a.setConditions(Codes.blankToNull(req.conditions()));
        if (req.status() != null) a.setStatus(OrderSupplier.Status.valueOf(req.status()));
        a.getItemIds().clear();
        a.getItemIds().addAll(itemIds);
    }

    public List<AssignmentDto> assignmentDtos(List<OrderSupplier> list) {
        boolean money = CurrentUser.has(Perms.SUPPLIER_PAYMENTS_VIEW) || CurrentUser.has(Perms.COSTS_VIEW);
        Map<Long, String> names = suppliers.findAllById(list.stream().map(OrderSupplier::getSupplierId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Supplier::getId, Supplier::getTradeName));
        return list.stream().map(a -> new AssignmentDto(a.getId(), a.getSupplierId(), names.get(a.getSupplierId()), a.getDescription(),
                money ? a.getAgreedCost() : null, money ? a.getAdvanceRequired() : null, money ? a.getTotalPaid() : null,
                money ? a.getBalance() : null, money ? BalanceCalculator.advancePending(a.getAdvanceRequired(), a.getTotalPaid()) : null,
                a.getEstimatedDelivery(), a.getConditions(), a.getStatus().name(), new TreeSet<>(a.getItemIds()), a.getVersion())).toList();
    }

    // =================================================================== apoyo

    public Order find(Long id) {
        return orders.findById(id).orElseThrow(() -> ApiException.notFound("El pedido"));
    }

    private OrderDetail detail(Order o) {
        boolean money = CurrentUser.has(Perms.CUSTOMER_PAYMENTS_VIEW);
        boolean costs = CurrentUser.has(Perms.COSTS_VIEW);
        boolean supplierMoney = CurrentUser.has(Perms.SUPPLIER_PAYMENTS_VIEW) || costs;
        boolean profits = CurrentUser.has(Perms.PROFITS_VIEW);
        String qFolio = quotations.findById(o.getQuotationId()).map(Quotation::getFolio).orElse(null);
        List<OrderItem> orderItems = items.findByOrderIdOrderBySortOrderAscIdAsc(o.getId());
        Map<Long, List<OrderItemComponent>> comps = orderItems.isEmpty() ? Map.of()
                : components.findByOrderItemIdInOrderBySortOrderAscIdAsc(orderItems.stream().map(OrderItem::getId).toList()).stream()
                .collect(Collectors.groupingBy(OrderItemComponent::getOrderItemId));
        List<OrderItemDto> its = orderItems.stream()
                .map(i -> {
                    LineSnapshot s = i.getSnapshot();
                    List<QuotationDtos.ComponentDto> cd = comps.getOrDefault(i.getId(), List.of()).stream()
                            .map(c -> QuotationService.componentDto(c, costs)).toList();
                    return new OrderItemDto(i.getId(), i.getProductId(), i.getCategoryName(), i.getBaseCode(), i.getDescription(),
                            i.getOptionsText(), i.getDimensionsText(), s == null ? null : s.getMaterialsText(),
                            s == null ? null : s.getManufacturingTimeText(), i.getImageUrl(), s != null && s.isCustomDimensions(),
                            QuotationService.customDto(s, costs, i.getDimensionsText()), i.getQuantity(), i.getUnitPrice(),
                            i.getGrossAmount() == null ? i.getNetAmount() : i.getGrossAmount(), i.getDiscountAmount(), i.getNetAmount(),
                            costs ? i.getUnitCost() : null, cd);
                }).toList();
        List<OrderSupplier> as = assignments.findByOrderIdOrderByIdAsc(o.getId());
        BigDecimal agreed = Money.zero(), paid = Money.zero();
        for (OrderSupplier a : as) {
            if (a.getStatus() == OrderSupplier.Status.CANCELLED) continue;
            agreed = agreed.add(a.getAgreedCost());
            paid = paid.add(a.getTotalPaid());
        }
        // Utilidad bruta estimada: venta sin IVA − (costos acordados con proveedores, o costo estimado si aún no hay asignaciones)
        BigDecimal comparableCost = agreed.signum() > 0 ? agreed : o.getEstimatedCost();
        BigDecimal profit = profits ? o.getSubtotal().subtract(comparableCost) : null;
        List<HistoryEntry> history = auditLogs.findByEntityTypeAndEntityIdOrderByCreatedAtDesc("ORDER", String.valueOf(o.getId())).stream()
                .map((AuditLog l) -> new HistoryEntry(l.getCreatedAt(), l.getUserEmail(), l.getAction(), l.getDescription())).toList();
        List<String> allowed = TRANSITIONS.get(o.getStatus()).stream().map(Enum::name).toList();
        return new OrderDetail(o.getId(), o.getFolio(), o.getQuotationId(), qFolio, o.getCustomerId(), o.getCustomerName(),
                o.getCustomerPhone(), o.getCustomerEmail(), o.getStatus().name(), o.getFinancialStatus().name(), o.getEstimatedDelivery(),
                o.getDeliveryAddress(), o.getNotes(), o.getQuotationNotes(), o.getCurrency(), o.getProductsSubtotal(), o.getDiscountAmount(),
                o.getFreightAmount(), o.getPackagingAmount(), o.getSubtotal(), o.isApplyTax(), o.getTaxRate(), o.getTaxAmount(), o.getTotal(),
                o.getAdvancePercent(), o.getAdvanceRequired(), money ? o.getTotalPaid() : null, money ? o.getBalance() : null,
                money ? BalanceCalculator.advancePending(o.getAdvanceRequired(), o.getTotalPaid()) : null,
                costs ? o.getEstimatedCost() : null, supplierMoney ? agreed : null, supplierMoney ? paid : null,
                supplierMoney ? agreed.subtract(paid) : null, profit, its, assignmentDtos(as), terms(o), PdfOptions.parse(mapper, o.getPdfOptions()),
                allowed, history,
                o.getConfirmedAt(), o.getDeliveredAt(), o.getCancelledAt(), o.getCancelReason(), o.getCreatedAt(), o.getVersion());
    }

    public List<SettingsService.TermSnapshot> terms(Order o) {
        if (o.getTermsSnapshot() == null) return settings.currentTerms();
        try {
            return mapper.readValue(o.getTermsSnapshot(), new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    @Transactional
    public OrderDetail updatePdfOptions(Long id, PdfOptions options) {
        Order o = find(id);
        o.setPdfOptions(options.toJson(mapper));
        orders.save(o);
        return detail(o);
    }

    public static String statusName(Order.Status s) {
        return switch (s) {
            case PENDING_CONFIRMATION -> "Pendiente de confirmación";
            case CONFIRMED -> "Confirmado";
            case IN_PRODUCTION -> "En fabricación";
            case READY_FOR_DELIVERY -> "Listo para entrega";
            case DELIVERED -> "Entregado";
            case CANCELLED -> "Cancelado";
        };
    }

    public static Function<Order, String> folio() {
        return Order::getFolio;
    }
}
