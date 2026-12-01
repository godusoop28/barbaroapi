package com.barbaro.api.payments;

import com.barbaro.api.orders.Order;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class BalanceCalculatorTest {
    static BigDecimal d(String v) { return new BigDecimal(v); }

    @Test
    void documentScenarioCustomer() {
        // Pedido de $50,000 con cobros de 15,000 + 10,000 + 5,000
        BigDecimal paid = d("15000").add(d("10000")).add(d("5000"));
        assertThat(paid).isEqualByComparingTo("30000");
        assertThat(BalanceCalculator.balance(d("50000"), paid)).isEqualByComparingTo("20000.00");
        assertThat(BalanceCalculator.status(d("50000"), d("30000"), paid)).isEqualTo(Order.FinancialStatus.ADVANCE_COVERED);
        assertThat(BalanceCalculator.advancePending(d("30000"), paid)).isEqualByComparingTo("0.00");
    }

    @Test
    void documentScenarioSupplier() {
        BigDecimal paid = d("8000").add(d("6000"));
        assertThat(BalanceCalculator.balance(d("28000"), paid)).isEqualByComparingTo("14000.00");
    }

    @Test
    void statuses() {
        assertThat(BalanceCalculator.status(d("1000"), d("600"), d("0"))).isEqualTo(Order.FinancialStatus.NO_PAYMENTS);
        assertThat(BalanceCalculator.status(d("1000"), d("600"), d("300"))).isEqualTo(Order.FinancialStatus.PARTIAL_ADVANCE);
        assertThat(BalanceCalculator.status(d("1000"), d("600"), d("600"))).isEqualTo(Order.FinancialStatus.ADVANCE_COVERED);
        assertThat(BalanceCalculator.status(d("1000"), d("600"), d("800"))).isEqualTo(Order.FinancialStatus.PARTIAL_PAYMENT);
        assertThat(BalanceCalculator.status(d("1000"), d("600"), d("1000"))).isEqualTo(Order.FinancialStatus.PAID);
        assertThat(BalanceCalculator.status(d("1000"), d("600"), d("1200"))).isEqualTo(Order.FinancialStatus.CREDIT_BALANCE);
        assertThat(BalanceCalculator.status(d("1000"), d("0"), d("100"))).isEqualTo(Order.FinancialStatus.PARTIAL_PAYMENT);
    }

    @Test
    void kinds() {
        assertThat(BalanceCalculator.kind(d("1000"), d("600"), d("0"), d("600"))).isEqualTo(PaymentEnums.Kind.ADVANCE);
        assertThat(BalanceCalculator.kind(d("1000"), d("600"), d("600"), d("200"))).isEqualTo(PaymentEnums.Kind.PARTIAL);
        assertThat(BalanceCalculator.kind(d("1000"), d("600"), d("800"), d("200"))).isEqualTo(PaymentEnums.Kind.SETTLEMENT);
        assertThat(BalanceCalculator.kind(d("1000"), d("600"), d("0"), d("1000"))).isEqualTo(PaymentEnums.Kind.SETTLEMENT);
    }

    @Test
    void advancePendingNeverNegative() {
        assertThat(BalanceCalculator.advancePending(d("600"), d("900"))).isEqualByComparingTo("0.00");
        assertThat(BalanceCalculator.advancePending(d("600"), d("100"))).isEqualByComparingTo("500.00");
    }
}
