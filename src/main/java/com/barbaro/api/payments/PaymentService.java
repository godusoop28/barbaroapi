package com.barbaro.api.payments;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.BusinessClock;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.Money;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.customers.Customer;
import com.barbaro.api.customers.CustomerRepository;
import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.barbaro.api.orders.*;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.settings.DocumentSequenceService;
import com.barbaro.api.settings.SettingsService;
import com.barbaro.api.suppliers.Supplier;
import com.barbaro.api.suppliers.SupplierRepository;
import com.barbaro.api.users.User;
import com.barbaro.api.users.UserRepository;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class PaymentService {
    private final CustomerPaymentRepository customerPayments;
    private final SupplierPaymentRepository supplierPayments;
    private final OrderRepository orders;
    private final OrderSupplierRepository assignments;
    private final CustomerRepository customers;
    private final SupplierRepository suppliers;
    private final UserRepository users;
    private final DocumentSequenceService sequences;
    private final SettingsService settings;
    private final FileService files;
    private final AuditService audit;
    private final BusinessClock clock;
    private final JdbcTemplate jdbc;

    // ------------------------------------------------------------------ DTOs
    public record PaymentRequest(@NotNull(message = "Indica la fecha del pago.") LocalDate paymentDate,
                                 @NotNull(message = "Indica el importe.") @DecimalMin(value = "0.01", message = "El importe debe ser mayor a cero.")
                                 @Digits(integer = 12, fraction = 2, message = "Usa máximo dos decimales.") BigDecimal amount,
                                 @NotNull(message = "Selecciona el método de pago.") PaymentEnums.Method method,
                                 @Size(max = 120) String reference,
                                 Long attachmentId,
                                 @Size(max = 1000) String notes,
                                 Long orderSupplierId,
                                 @Size(max = 64) String idempotencyKey) {}

    public record VoidRequest(@NotBlank(message = "Escribe el motivo de la anulación.") @Size(min = 5, max = 500, message = "Describe el motivo (mínimo 5 caracteres).") String reason) {}

    public record PaymentDto(Long id, String folio, String type, Long orderId, String orderFolio, Long partyId, String partyName,
                             Long orderSupplierId, LocalDate paymentDate, BigDecimal amount, String currency, String method,
                             String kind, String reference, FileService.FileDto attachment, String notes, String status,
                             String voidReason, String voidedByName, Instant voidedAt, String createdByName, Instant createdAt) {}

    public record ReceivableDto(Long orderId, String orderFolio, Long customerId, String customerName, BigDecimal total,
                                BigDecimal advanceRequired, BigDecimal paid, BigDecimal balance, BigDecimal advancePending,
                                LocalDate estimatedDelivery, String status, String financialStatus) {}

    public record PayableDto(Long assignmentId, Long orderId, String orderFolio, Long supplierId, String supplierName,
                             String description, BigDecimal agreedCost, BigDecimal advanceRequired, BigDecimal paid,
                             BigDecimal balance, LocalDate estimatedDelivery, String status) {}

    public record FinanceSummary(BigDecimal receivableTotal, BigDecimal payableTotal, BigDecimal collectedInPeriod,
                                 BigDecimal paidInPeriod, BigDecimal difference) {}

    public PaymentService(CustomerPaymentRepository customerPayments, SupplierPaymentRepository supplierPayments,
                          OrderRepository orders, OrderSupplierRepository assignments, CustomerRepository customers,
                          SupplierRepository suppliers, UserRepository users, DocumentSequenceService sequences,
                          SettingsService settings, FileService files, AuditService audit, BusinessClock clock, JdbcTemplate jdbc) {
        this.customerPayments = customerPayments;
        this.supplierPayments = supplierPayments;
        this.orders = orders;
        this.assignments = assignments;
        this.customers = customers;
        this.suppliers = suppliers;
        this.users = users;
        this.sequences = sequences;
        this.settings = settings;
        this.files = files;
        this.audit = audit;
        this.clock = clock;
        this.jdbc = jdbc;
    }

    // =================================================================== cobros a clientes

    /**
     * Registra un cobro. La fila del pedido se bloquea (SELECT ... FOR UPDATE) para que dos registros
     * simultáneos no calculen saldos con información desactualizada. La llave de idempotencia evita
     * duplicados por doble clic o reintentos de red.
     */
    @Transactional
    public PaymentDto registerCustomerPayment(Long orderId, PaymentRequest req) {
        if (req.idempotencyKey() != null) {
            Optional<CustomerPayment> dup = customerPayments.findByIdempotencyKey(req.idempotencyKey());
            if (dup.isPresent()) {
                if (!dup.get().getOrderId().equals(orderId)) throw ApiException.conflict("La llave del movimiento ya se usó en otro pedido.");
                return toDto(dup.get());
            }
        }
        Order o = orders.findForUpdate(orderId).orElseThrow(() -> ApiException.notFound("El pedido"));
        if (o.getStatus() == Order.Status.CANCELLED) throw ApiException.business("El pedido está cancelado; no se pueden registrar cobros.");
        validateDate(req.paymentDate());
        BigDecimal amount = Money.money(req.amount());
        BigDecimal paidBefore = Money.money(customerPayments.sumValid(orderId));
        BigDecimal balance = BalanceCalculator.balance(o.getTotal(), paidBefore);
        if (amount.compareTo(balance) > 0 && !settings.entity().isAllowCustomerCredit()) {
            throw ApiException.field("amount", "El importe ($" + amount.toPlainString() + ") supera el saldo pendiente ($"
                    + balance.toPlainString() + "). No se permiten pagos mayores al saldo.");
        }
        if (req.attachmentId() != null) files.link(req.attachmentId(), StoredFile.Purpose.PAYMENT_RECEIPT);
        CustomerPayment p = new CustomerPayment();
        p.setFolio(sequences.next("CUSTOMER_PAYMENT"));
        p.setOrderId(orderId);
        p.setCustomerId(o.getCustomerId());
        p.setPaymentDate(req.paymentDate());
        p.setAmount(amount);
        p.setCurrency(o.getCurrency());
        p.setMethod(req.method());
        p.setKind(BalanceCalculator.kind(o.getTotal(), o.getAdvanceRequired(), paidBefore, amount));
        p.setReference(Codes.blankToNull(req.reference()));
        p.setAttachmentId(req.attachmentId());
        p.setNotes(Codes.blankToNull(req.notes()));
        p.setIdempotencyKey(Codes.blankToNull(req.idempotencyKey()));
        p.setCreatedBy(CurrentUser.get().id());
        p.setCreatedAt(clock.now());
        customerPayments.save(p);
        customerPayments.flush();
        refreshOrderBalance(o);
        audit.record("CUSTOMER_PAYMENT_REGISTERED", "ORDER", orderId, "Registró " + kindName(p.getKind()).toLowerCase(Locale.ROOT)
                + " " + p.getFolio() + " por $" + amount.toPlainString() + " del pedido " + o.getFolio());
        return toDto(p);
    }

    @Transactional
    public PaymentDto voidCustomerPayment(Long paymentId, VoidRequest req) {
        CustomerPayment p = customerPayments.findById(paymentId).orElseThrow(() -> ApiException.notFound("El movimiento"));
        Order o = orders.findForUpdate(p.getOrderId()).orElseThrow();
        if (p.getStatus() == PaymentEnums.Status.VOIDED) throw ApiException.business("El movimiento ya está anulado.");
        p.setStatus(PaymentEnums.Status.VOIDED);
        p.setVoidReason(req.reason().trim());
        p.setVoidedBy(CurrentUser.get().id());
        p.setVoidedAt(clock.now());
        customerPayments.saveAndFlush(p);
        refreshOrderBalance(o);
        audit.record("CUSTOMER_PAYMENT_VOIDED", "ORDER", o.getId(), "Anuló el cobro " + p.getFolio() + " por $" + p.getAmount().toPlainString()
                + " del pedido " + o.getFolio() + ". Motivo: " + p.getVoidReason());
        return toDto(p);
    }

    private void refreshOrderBalance(Order o) {
        BigDecimal paid = Money.money(customerPayments.sumValid(o.getId()));
        o.setTotalPaid(paid);
        o.setBalance(BalanceCalculator.balance(o.getTotal(), paid));
        o.setFinancialStatus(BalanceCalculator.status(o.getTotal(), o.getAdvanceRequired(), paid));
        orders.saveAndFlush(o);
    }

    // =================================================================== pagos a proveedores

    @Transactional
    public PaymentDto registerSupplierPayment(Long orderId, PaymentRequest req) {
        if (req.orderSupplierId() == null) throw ApiException.field("orderSupplierId", "Selecciona el proveedor del pedido al que corresponde el pago.");
        if (req.idempotencyKey() != null) {
            Optional<SupplierPayment> dup = supplierPayments.findByIdempotencyKey(req.idempotencyKey());
            if (dup.isPresent()) {
                if (!dup.get().getOrderSupplierId().equals(req.orderSupplierId())) throw ApiException.conflict("La llave del movimiento ya se usó en otro pago.");
                return toDto(dup.get());
            }
        }
        OrderSupplier a = assignments.findForUpdate(req.orderSupplierId()).orElseThrow(() -> ApiException.notFound("La asignación del proveedor"));
        // Impide contabilizar el pago de un proveedor en el pedido de otro
        if (!a.getOrderId().equals(orderId)) throw ApiException.field("orderSupplierId", "El proveedor seleccionado no pertenece a este pedido.");
        if (a.getStatus() == OrderSupplier.Status.CANCELLED) throw ApiException.business("La asignación del proveedor está cancelada.");
        Order o = orders.findById(orderId).orElseThrow();
        validateDate(req.paymentDate());
        BigDecimal amount = Money.money(req.amount());
        BigDecimal paidBefore = Money.money(supplierPayments.sumValid(a.getId()));
        BigDecimal balance = BalanceCalculator.balance(a.getAgreedCost(), paidBefore);
        if (amount.compareTo(balance) > 0) {
            throw ApiException.field("amount", "El importe ($" + amount.toPlainString() + ") supera el saldo pendiente con el proveedor ($"
                    + balance.toPlainString() + ").");
        }
        if (req.attachmentId() != null) files.link(req.attachmentId(), StoredFile.Purpose.PAYMENT_RECEIPT);
        SupplierPayment p = new SupplierPayment();
        p.setFolio(sequences.next("SUPPLIER_PAYMENT"));
        p.setOrderSupplierId(a.getId());
        p.setOrderId(orderId);
        p.setSupplierId(a.getSupplierId());
        p.setPaymentDate(req.paymentDate());
        p.setAmount(amount);
        p.setCurrency(o.getCurrency());
        p.setMethod(req.method());
        p.setKind(BalanceCalculator.kind(a.getAgreedCost(), a.getAdvanceRequired(), paidBefore, amount));
        p.setReference(Codes.blankToNull(req.reference()));
        p.setAttachmentId(req.attachmentId());
        p.setNotes(Codes.blankToNull(req.notes()));
        p.setIdempotencyKey(Codes.blankToNull(req.idempotencyKey()));
        p.setCreatedBy(CurrentUser.get().id());
        p.setCreatedAt(clock.now());
        supplierPayments.save(p);
        supplierPayments.flush();
        refreshAssignment(a);
        String supplier = suppliers.findById(a.getSupplierId()).map(Supplier::getTradeName).orElse("");
        audit.record("SUPPLIER_PAYMENT_REGISTERED", "ORDER", orderId, "Registró pago " + p.getFolio() + " por $" + amount.toPlainString()
                + " a " + supplier + " (pedido " + o.getFolio() + ")");
        return toDto(p);
    }

    @Transactional
    public PaymentDto voidSupplierPayment(Long paymentId, VoidRequest req) {
        SupplierPayment p = supplierPayments.findById(paymentId).orElseThrow(() -> ApiException.notFound("El movimiento"));
        OrderSupplier a = assignments.findForUpdate(p.getOrderSupplierId()).orElseThrow();
        if (p.getStatus() == PaymentEnums.Status.VOIDED) throw ApiException.business("El movimiento ya está anulado.");
        p.setStatus(PaymentEnums.Status.VOIDED);
        p.setVoidReason(req.reason().trim());
        p.setVoidedBy(CurrentUser.get().id());
        p.setVoidedAt(clock.now());
        supplierPayments.saveAndFlush(p);
        refreshAssignment(a);
        audit.record("SUPPLIER_PAYMENT_VOIDED", "ORDER", p.getOrderId(), "Anuló el pago " + p.getFolio() + " por $" + p.getAmount().toPlainString()
                + ". Motivo: " + p.getVoidReason());
        return toDto(p);
    }

    private void refreshAssignment(OrderSupplier a) {
        BigDecimal paid = Money.money(supplierPayments.sumValid(a.getId()));
        a.setTotalPaid(paid);
        a.setBalance(BalanceCalculator.balance(a.getAgreedCost(), paid));
        assignments.saveAndFlush(a);
    }

    // =================================================================== consultas

    @Transactional(readOnly = true)
    public List<PaymentDto> orderCustomerPayments(Long orderId) {
        orders.findById(orderId).orElseThrow(() -> ApiException.notFound("El pedido"));
        return customerPayments.findByOrderIdOrderByPaymentDateAscIdAsc(orderId).stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<PaymentDto> orderSupplierPayments(Long orderId) {
        orders.findById(orderId).orElseThrow(() -> ApiException.notFound("El pedido"));
        return supplierPayments.findByOrderIdOrderByPaymentDateAscIdAsc(orderId).stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentDto> customerPayments(Long customerId, Long orderId, PaymentEnums.Method method, PaymentEnums.Status status,
                                                     LocalDate from, LocalDate to, Integer page, Integer size) {
        var pageable = Pagination.of(page, size, "paymentDate,desc", Set.of("paymentDate"), "paymentDate,desc");
        var result = customerPayments.search(customerId, orderId, method, status, from, to, pageable);
        return PageResponse.of(result, result.getContent().stream().map(this::toDto).toList());
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentDto> supplierPayments(Long supplierId, Long orderId, PaymentEnums.Method method, PaymentEnums.Status status,
                                                     LocalDate from, LocalDate to, Integer page, Integer size) {
        var pageable = Pagination.of(page, size, "paymentDate,desc", Set.of("paymentDate"), "paymentDate,desc");
        var result = supplierPayments.search(supplierId, orderId, method, status, from, to, pageable);
        return PageResponse.of(result, result.getContent().stream().map(this::toDto).toList());
    }

    /** Cuentas por cobrar: pedidos no cancelados con saldo distinto de cero. */
    @Transactional(readOnly = true)
    public List<ReceivableDto> receivables(Long customerId, String financialStatus, LocalDate from, LocalDate to, String q) {
        StringBuilder sql = new StringBuilder("""
                select o.id, o.folio, o.customer_id, o.customer_name, o.total, o.advance_required, o.total_paid, o.balance,
                       o.estimated_delivery, o.status, o.financial_status
                from orders o where o.status <> 'CANCELLED' and o.balance <> 0""");
        List<Object> args = new ArrayList<>();
        if (customerId != null) { sql.append(" and o.customer_id = ?"); args.add(customerId); }
        if (financialStatus != null && !financialStatus.isBlank()) { sql.append(" and o.financial_status = ?"); args.add(financialStatus); }
        if (from != null) { sql.append(" and o.created_at >= ?"); args.add(java.sql.Timestamp.from(clock.startOfDay(from))); }
        if (to != null) { sql.append(" and o.created_at < ?"); args.add(java.sql.Timestamp.from(clock.startOfDay(to.plusDays(1)))); }
        if (q != null && !q.isBlank()) { sql.append(" and (lower(o.folio) like ? or lower(o.customer_name) like ?)"); args.add(Codes.like(q)); args.add(Codes.like(q)); }
        sql.append(" order by o.balance desc limit 500");
        return jdbc.query(sql.toString(), (rs, i) -> {
            BigDecimal advance = rs.getBigDecimal(6), paid = rs.getBigDecimal(7);
            return new ReceivableDto(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4), rs.getBigDecimal(5), advance, paid,
                    rs.getBigDecimal(8), BalanceCalculator.advancePending(advance, paid),
                    rs.getObject(9, LocalDate.class), rs.getString(10), rs.getString(11));
        }, args.toArray());
    }

    /** Cuentas por pagar: asignaciones activas con saldo pendiente. */
    @Transactional(readOnly = true)
    public List<PayableDto> payables(Long supplierId, Long orderId, String q) {
        StringBuilder sql = new StringBuilder("""
                select a.id, a.order_id, o.folio, a.supplier_id, s.trade_name, a.description, a.agreed_cost, a.advance_required,
                       a.total_paid, a.balance, a.estimated_delivery, a.status
                from order_suppliers a join orders o on o.id = a.order_id join suppliers s on s.id = a.supplier_id
                where a.status <> 'CANCELLED' and a.balance > 0""");
        List<Object> args = new ArrayList<>();
        if (supplierId != null) { sql.append(" and a.supplier_id = ?"); args.add(supplierId); }
        if (orderId != null) { sql.append(" and a.order_id = ?"); args.add(orderId); }
        if (q != null && !q.isBlank()) { sql.append(" and (lower(o.folio) like ? or lower(s.trade_name) like ?)"); args.add(Codes.like(q)); args.add(Codes.like(q)); }
        sql.append(" order by a.balance desc limit 500");
        return jdbc.query(sql.toString(), (rs, i) -> new PayableDto(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4),
                rs.getString(5), rs.getString(6), rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getBigDecimal(10),
                rs.getObject(11, LocalDate.class), rs.getString(12)), args.toArray());
    }

    /**
     * Indicadores del centro de pagos. "Diferencia" = cobros − pagos registrados en el periodo;
     * NO es utilidad neta (no incluye otros gastos ni impuestos).
     */
    @Transactional(readOnly = true)
    public FinanceSummary summary(LocalDate from, LocalDate to, boolean includeReceivables, boolean includePayables) {
        LocalDate f = from == null ? clock.today().withDayOfMonth(1) : from;
        LocalDate t = to == null ? clock.today() : to;
        BigDecimal receivable = includeReceivables ? nz(jdbc.queryForObject(
                "select coalesce(sum(balance),0) from orders where status <> 'CANCELLED' and balance > 0", BigDecimal.class)) : null;
        BigDecimal payable = includePayables ? nz(jdbc.queryForObject(
                "select coalesce(sum(balance),0) from order_suppliers where status <> 'CANCELLED' and balance > 0", BigDecimal.class)) : null;
        BigDecimal collected = includeReceivables ? nz(jdbc.queryForObject(
                "select coalesce(sum(amount),0) from customer_payments where status = 'VALID' and payment_date between ? and ?", BigDecimal.class, f, t)) : null;
        BigDecimal paid = includePayables ? nz(jdbc.queryForObject(
                "select coalesce(sum(amount),0) from supplier_payments where status = 'VALID' and payment_date between ? and ?", BigDecimal.class, f, t)) : null;
        BigDecimal diff = collected != null && paid != null ? collected.subtract(paid) : null;
        return new FinanceSummary(receivable, payable, collected, paid, diff);
    }

    // =================================================================== apoyo

    private void validateDate(LocalDate d) {
        if (d.isAfter(clock.today().plusDays(1))) throw ApiException.field("paymentDate", "La fecha del pago no puede estar en el futuro.");
        if (d.isBefore(clock.today().minusYears(5))) throw ApiException.field("paymentDate", "La fecha del pago no es válida.");
    }

    private PaymentDto toDto(CustomerPayment p) {
        String party = customers.findById(p.getCustomerId()).map(Customer::displayName).orElse(null);
        String folio = orders.findById(p.getOrderId()).map(Order::getFolio).orElse(null);
        return new PaymentDto(p.getId(), p.getFolio(), "CUSTOMER", p.getOrderId(), folio, p.getCustomerId(), party, null,
                p.getPaymentDate(), p.getAmount(), p.getCurrency(), p.getMethod().name(), p.getKind().name(), p.getReference(),
                p.getAttachmentId() == null ? null : files.dto(p.getAttachmentId()), p.getNotes(), p.getStatus().name(),
                p.getVoidReason(), userName(p.getVoidedBy()), p.getVoidedAt(), userName(p.getCreatedBy()), p.getCreatedAt());
    }

    private PaymentDto toDto(SupplierPayment p) {
        String party = suppliers.findById(p.getSupplierId()).map(Supplier::getTradeName).orElse(null);
        String folio = orders.findById(p.getOrderId()).map(Order::getFolio).orElse(null);
        return new PaymentDto(p.getId(), p.getFolio(), "SUPPLIER", p.getOrderId(), folio, p.getSupplierId(), party, p.getOrderSupplierId(),
                p.getPaymentDate(), p.getAmount(), p.getCurrency(), p.getMethod().name(), p.getKind().name(), p.getReference(),
                p.getAttachmentId() == null ? null : files.dto(p.getAttachmentId()), p.getNotes(), p.getStatus().name(),
                p.getVoidReason(), userName(p.getVoidedBy()), p.getVoidedAt(), userName(p.getCreatedBy()), p.getCreatedAt());
    }

    private String userName(Long id) {
        if (id == null) return null;
        return users.findById(id).map(User::getFullName).orElse("");
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    public static String kindName(PaymentEnums.Kind k) {
        return switch (k) {
            case ADVANCE -> "Anticipo";
            case PARTIAL -> "Abono";
            case SETTLEMENT -> "Liquidación";
        };
    }
}
