package com.barbaro.api.dashboard;

import com.barbaro.api.common.BusinessClock;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/**
 * Indicadores calculados directamente en PostgreSQL. Se distingue explícitamente entre:
 * importe COTIZADO (cotizaciones emitidas), VENDIDO (pedidos confirmados a partir de cotizaciones aceptadas),
 * COBRADO (movimientos de cobro válidos) y PENDIENTE de cobro (saldo de pedidos).
 */
@Service
public class DashboardService {
    private final JdbcTemplate jdbc;
    private final BusinessClock clock;

    public record Summary(LocalDate from, LocalDate to, long activeProducts, long categories, long pendingQuotations,
                          long acceptedQuotations, long activeOrders, long ordersPendingAdvance, BigDecimal quotedAmount,
                          BigDecimal soldAmount, BigDecimal receivableTotal, BigDecimal payableTotal,
                          BigDecimal collectedInPeriod, BigDecimal paidInPeriod) {}

    public record MonthPoint(String month, long quotations, BigDecimal quoted, BigDecimal sold, BigDecimal collected, BigDecimal paid) {}

    public record StatusCount(String status, long count) {}

    public record Charts(List<MonthPoint> months, List<StatusCount> ordersByStatus) {}

    public record Activity(Instant at, String userEmail, String action, String entityType, String entityId, String description) {}

    public DashboardService(JdbcTemplate jdbc, BusinessClock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Summary summary(LocalDate from, LocalDate to) {
        LocalDate f = from == null ? clock.today().withDayOfMonth(1) : from;
        LocalDate t = to == null ? clock.today() : to;
        Timestamp fi = Timestamp.from(clock.startOfDay(f)), ti = Timestamp.from(clock.startOfDay(t.plusDays(1)));
        boolean receivables = CurrentUser.has(Perms.CUSTOMER_PAYMENTS_VIEW);
        boolean payables = CurrentUser.has(Perms.SUPPLIER_PAYMENTS_VIEW);
        boolean quotations = CurrentUser.has(Perms.QUOTATIONS_VIEW);
        boolean orders = CurrentUser.has(Perms.ORDERS_VIEW);
        return new Summary(f, t,
                count("select count(*) from products where active"),
                count("select count(*) from categories where active"),
                quotations ? count("select count(*) from quotations where status in ('ISSUED','SENT')") : 0,
                quotations ? count("select count(*) from quotations where status = 'ACCEPTED'") : 0,
                orders ? count("select count(*) from orders where status not in ('DELIVERED','CANCELLED')") : 0,
                orders ? count("select count(*) from orders where status <> 'CANCELLED' and financial_status in ('NO_PAYMENTS','PARTIAL_ADVANCE')") : 0,
                quotations ? money("select coalesce(sum(total),0) from quotations where issued_at >= ? and issued_at < ? and status <> 'DRAFT'", fi, ti) : null,
                orders ? money("select coalesce(sum(total),0) from orders where created_at >= ? and created_at < ? and status <> 'CANCELLED'", fi, ti) : null,
                receivables ? money("select coalesce(sum(balance),0) from orders where status <> 'CANCELLED' and balance > 0") : null,
                payables ? money("select coalesce(sum(balance),0) from order_suppliers where status <> 'CANCELLED' and balance > 0") : null,
                receivables ? money("select coalesce(sum(amount),0) from customer_payments where status = 'VALID' and payment_date between ? and ?", f, t) : null,
                payables ? money("select coalesce(sum(amount),0) from supplier_payments where status = 'VALID' and payment_date between ? and ?", f, t) : null);
    }

    @Transactional(readOnly = true)
    public Charts charts(LocalDate from, LocalDate to) {
        LocalDate t = to == null ? clock.today() : to;
        LocalDate f = from == null ? t.minusMonths(11).withDayOfMonth(1) : from.withDayOfMonth(1);
        if (f.isBefore(t.minusYears(3))) f = t.minusYears(3).withDayOfMonth(1);
        String tz = clock.zone().getId();
        Timestamp fi = Timestamp.from(clock.startOfDay(f)), ti = Timestamp.from(clock.startOfDay(t.plusDays(1)));
        Map<String, long[]> counts = new LinkedHashMap<>();
        Map<String, BigDecimal[]> amounts = new LinkedHashMap<>();
        for (YearMonth m = YearMonth.from(f); !m.isAfter(YearMonth.from(t)); m = m.plusMonths(1)) {
            counts.put(m.toString(), new long[]{0});
            amounts.put(m.toString(), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
        }
        boolean quotations = CurrentUser.has(Perms.QUOTATIONS_VIEW), orders = CurrentUser.has(Perms.ORDERS_VIEW);
        boolean rec = CurrentUser.has(Perms.CUSTOMER_PAYMENTS_VIEW), pay = CurrentUser.has(Perms.SUPPLIER_PAYMENTS_VIEW);
        if (quotations) {
            jdbc.query("""
                    select to_char(issued_at at time zone ?, 'YYYY-MM'), count(*), coalesce(sum(total),0)
                    from quotations where issued_at >= ? and issued_at < ? group by 1""", rs -> {
                String k = rs.getString(1);
                if (counts.containsKey(k)) { counts.get(k)[0] = rs.getLong(2); amounts.get(k)[0] = rs.getBigDecimal(3); }
            }, tz, fi, ti);
        }
        if (orders) {
            jdbc.query("""
                    select to_char(created_at at time zone ?, 'YYYY-MM'), coalesce(sum(total),0)
                    from orders where created_at >= ? and created_at < ? and status <> 'CANCELLED' group by 1""", rs -> {
                String k = rs.getString(1);
                if (amounts.containsKey(k)) amounts.get(k)[1] = rs.getBigDecimal(2);
            }, tz, fi, ti);
        }
        if (rec) {
            jdbc.query("""
                    select to_char(payment_date, 'YYYY-MM'), coalesce(sum(amount),0) from customer_payments
                    where status = 'VALID' and payment_date between ? and ? group by 1""", rs -> {
                String k = rs.getString(1);
                if (amounts.containsKey(k)) amounts.get(k)[2] = rs.getBigDecimal(2);
            }, f, t);
        }
        if (pay) {
            jdbc.query("""
                    select to_char(payment_date, 'YYYY-MM'), coalesce(sum(amount),0) from supplier_payments
                    where status = 'VALID' and payment_date between ? and ? group by 1""", rs -> {
                String k = rs.getString(1);
                if (amounts.containsKey(k)) amounts.get(k)[3] = rs.getBigDecimal(2);
            }, f, t);
        }
        List<MonthPoint> months = new ArrayList<>();
        for (String k : counts.keySet()) {
            BigDecimal[] a = amounts.get(k);
            months.add(new MonthPoint(k, counts.get(k)[0], quotations ? a[0] : null, orders ? a[1] : null, rec ? a[2] : null, pay ? a[3] : null));
        }
        List<StatusCount> byStatus = orders
                ? jdbc.query("select status, count(*) from orders group by status order by 2 desc", (rs, i) -> new StatusCount(rs.getString(1), rs.getLong(2)))
                : List.of();
        return new Charts(months, byStatus);
    }

    private static final List<String> ACTIVITY_ACTIONS = List.of("QUOTATION_CREATED", "QUOTATION_ISSUED", "ORDER_CREATED",
            "CUSTOMER_PAYMENT_REGISTERED", "SUPPLIER_PAYMENT_REGISTERED", "PRODUCT_CREATED", "PRODUCT_UPDATED",
            "PRODUCT_PRICE_CHANGED", "MATERIAL_PRICE_CHANGED", "PRICING_RULE_CREATED", "PRICING_RULE_UPDATED",
            "ORDER_STATUS_CHANGED", "QUOTATION_STATUS_CHANGED", "CUSTOMER_PAYMENT_VOIDED", "SUPPLIER_PAYMENT_VOIDED");

    @Transactional(readOnly = true)
    public List<Activity> activity(int limit) {
        Set<String> allowed = new HashSet<>();
        if (CurrentUser.has(Perms.QUOTATIONS_VIEW)) allowed.addAll(List.of("QUOTATION_CREATED", "QUOTATION_ISSUED", "QUOTATION_STATUS_CHANGED"));
        if (CurrentUser.has(Perms.ORDERS_VIEW)) allowed.addAll(List.of("ORDER_CREATED", "ORDER_STATUS_CHANGED"));
        if (CurrentUser.has(Perms.CUSTOMER_PAYMENTS_VIEW)) allowed.addAll(List.of("CUSTOMER_PAYMENT_REGISTERED", "CUSTOMER_PAYMENT_VOIDED"));
        if (CurrentUser.has(Perms.SUPPLIER_PAYMENTS_VIEW)) allowed.addAll(List.of("SUPPLIER_PAYMENT_REGISTERED", "SUPPLIER_PAYMENT_VOIDED"));
        if (CurrentUser.has(Perms.PRODUCTS_VIEW)) allowed.addAll(List.of("PRODUCT_CREATED", "PRODUCT_UPDATED"));
        if (CurrentUser.has(Perms.PRICING_VIEW)) allowed.addAll(List.of("PRODUCT_PRICE_CHANGED", "MATERIAL_PRICE_CHANGED", "PRICING_RULE_CREATED", "PRICING_RULE_UPDATED"));
        if (allowed.isEmpty()) return List.of();
        List<String> actions = ACTIVITY_ACTIONS.stream().filter(allowed::contains).toList();
        int n = Math.min(Math.max(limit, 1), 50);
        return jdbc.query("""
                select created_at, user_email, action, entity_type, entity_id, description from audit_logs
                where action = any(?) order by created_at desc limit ?""",
                (rs, i) -> new Activity(rs.getTimestamp(1).toInstant(), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6)), (Object) actions.toArray(String[]::new), n);
    }

    private long count(String sql) {
        Long v = jdbc.queryForObject(sql, Long.class);
        return v == null ? 0 : v;
    }

    private BigDecimal money(String sql, Object... args) {
        BigDecimal v = jdbc.queryForObject(sql, BigDecimal.class, args);
        return v == null ? BigDecimal.ZERO : v;
    }
}
