package com.barbaro.api.payments;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Pantalla "Anticipos y pagos": sólo dos indicadores (anticipo pagado y saldo), filtro por cliente e
 * historial cronológico con acumulado pagado y saldo por pedido. Los pedidos cancelados no cuentan.
 * La política 60/40 es sólo de referencia: no condiciona los cálculos.
 */
@Service
public class CustomerLedgerService {
    private final JdbcTemplate jdbc;

    public CustomerLedgerService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Indicators(BigDecimal advancePaid, BigDecimal balance) {}

    public record OrderBalance(Long orderId, String orderFolio, Long customerId, String customerName, String status,
                               BigDecimal total, BigDecimal paid, BigDecimal balance, Instant createdAt) {}

    /** paidAfter/balanceAfter: acumulado del pedido después de este movimiento (los anulados no cambian el acumulado). */
    public record HistoryEntry(Long paymentId, String folio, LocalDate paymentDate, Instant createdAt, Long orderId, String orderFolio,
                               Long customerId, String customerName, BigDecimal amount, String method, String reference,
                               String status, String voidReason, BigDecimal orderTotal, BigDecimal paidAfter, BigDecimal balanceAfter) {}

    public record Ledger(Indicators indicators, List<OrderBalance> orders, List<HistoryEntry> history) {}

    @Transactional(readOnly = true)
    public Ledger ledger(Long customerId) {
        List<Object> args = new ArrayList<>();
        String filter = "";
        if (customerId != null) {
            filter = " and o.customer_id = ?";
            args.add(customerId);
        }
        List<OrderBalance> orders = jdbc.query("""
                select o.id, o.folio, o.customer_id, o.customer_name, o.status, o.total,
                       coalesce((select sum(p.amount) from customer_payments p where p.order_id = o.id and p.status = 'VALID'), 0) paid,
                       o.created_at
                from orders o where o.status <> 'CANCELLED'""" + filter + " order by o.created_at desc, o.id desc limit 1000",
                (rs, i) -> {
                    BigDecimal total = rs.getBigDecimal(6), paid = rs.getBigDecimal(7);
                    return new OrderBalance(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4), rs.getString(5), total,
                            paid, total.subtract(paid), rs.getTimestamp(8).toInstant());
                }, args.toArray());
        BigDecimal paid = BigDecimal.ZERO, balance = BigDecimal.ZERO;
        for (OrderBalance o : orders) {
            paid = paid.add(o.paid());
            balance = balance.add(o.balance());
        }

        List<HistoryEntry> raw = jdbc.query("""
                select p.id, p.folio, p.payment_date, p.created_at, o.id, o.folio, o.customer_id, o.customer_name, p.amount,
                       p.method, p.reference, p.status, p.void_reason, o.total
                from customer_payments p join orders o on o.id = p.order_id
                where o.status <> 'CANCELLED'""" + filter + " order by p.payment_date asc, p.id asc limit 5000",
                (rs, i) -> new HistoryEntry(rs.getLong(1), rs.getString(2), rs.getObject(3, LocalDate.class),
                        rs.getTimestamp(4).toInstant(), rs.getLong(5), rs.getString(6), rs.getLong(7), rs.getString(8),
                        rs.getBigDecimal(9), rs.getString(10), rs.getString(11), rs.getString(12), rs.getString(13),
                        rs.getBigDecimal(14), null, null), args.toArray());
        Map<Long, BigDecimal> running = new HashMap<>();
        List<HistoryEntry> history = new ArrayList<>();
        for (HistoryEntry h : raw) {
            BigDecimal acc = running.getOrDefault(h.orderId(), BigDecimal.ZERO);
            if ("VALID".equals(h.status())) acc = acc.add(h.amount());
            running.put(h.orderId(), acc);
            history.add(new HistoryEntry(h.paymentId(), h.folio(), h.paymentDate(), h.createdAt(), h.orderId(), h.orderFolio(),
                    h.customerId(), h.customerName(), h.amount(), h.method(), h.reference(), h.status(), h.voidReason(),
                    h.orderTotal(), acc, h.orderTotal().subtract(acc)));
        }
        Collections.reverse(history); // más reciente primero
        return new Ledger(new Indicators(paid, balance), orders, history);
    }
}
