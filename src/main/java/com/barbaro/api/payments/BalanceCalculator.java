package com.barbaro.api.payments;

import com.barbaro.api.common.Money;
import com.barbaro.api.orders.Order;

import java.math.BigDecimal;

/**
 * Cálculos de saldos (funciones puras):
 * total cobrado = suma de movimientos válidos; saldo = total − cobrado;
 * anticipo pendiente = max(0, anticipo requerido − cobrado).
 */
public final class BalanceCalculator {
    private BalanceCalculator() {}

    public static BigDecimal balance(BigDecimal total, BigDecimal paid) {
        return Money.money(total).subtract(Money.money(paid));
    }

    public static BigDecimal advancePending(BigDecimal advanceRequired, BigDecimal paid) {
        BigDecimal v = Money.money(advanceRequired).subtract(Money.money(paid));
        return v.signum() < 0 ? Money.zero() : v;
    }

    public static Order.FinancialStatus status(BigDecimal total, BigDecimal advanceRequired, BigDecimal paid) {
        BigDecimal t = Money.money(total), a = Money.money(advanceRequired), p = Money.money(paid);
        if (p.signum() == 0) return Order.FinancialStatus.NO_PAYMENTS;
        int vsTotal = p.compareTo(t);
        if (vsTotal > 0) return Order.FinancialStatus.CREDIT_BALANCE;
        if (vsTotal == 0) return Order.FinancialStatus.PAID;
        if (a.signum() > 0 && p.compareTo(a) < 0) return Order.FinancialStatus.PARTIAL_ADVANCE;
        if (a.signum() > 0 && p.compareTo(a) == 0) return Order.FinancialStatus.ADVANCE_COVERED;
        return Order.FinancialStatus.PARTIAL_PAYMENT;
    }

    /** Tipo de movimiento según el saldo antes del pago. */
    public static PaymentEnums.Kind kind(BigDecimal total, BigDecimal advanceRequired, BigDecimal paidBefore, BigDecimal amount) {
        BigDecimal after = Money.money(paidBefore).add(Money.money(amount));
        if (after.compareTo(Money.money(total)) >= 0) return PaymentEnums.Kind.SETTLEMENT;
        if (Money.money(paidBefore).compareTo(Money.money(advanceRequired)) < 0) return PaymentEnums.Kind.ADVANCE;
        return PaymentEnums.Kind.PARTIAL;
    }
}
