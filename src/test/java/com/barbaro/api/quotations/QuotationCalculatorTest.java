package com.barbaro.api.quotations;

import com.barbaro.api.common.ApiException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QuotationCalculatorTest {

    static BigDecimal d(String v) { return new BigDecimal(v); }

    @Test
    void illustrativeSingleLineMatchesEngine() {
        var line = QuotationCalculator.line(d("42525.00"), 1, "PERCENT", d("5"), d("28350"));
        var t = QuotationCalculator.totals(List.of(line), null, null, BigDecimal.ZERO, BigDecimal.ZERO, true, d("16"), d("60"));
        assertThat(t.productsSubtotal()).isEqualByComparingTo("42525.00");
        assertThat(t.lineDiscounts()).isEqualByComparingTo("2126.25");
        assertThat(t.taxBase()).isEqualByComparingTo("40398.75");
        assertThat(t.tax()).isEqualByComparingTo("6463.80");
        assertThat(t.total()).isEqualByComparingTo("46862.55");
        assertThat(t.advance()).isEqualByComparingTo("28117.53");
        assertThat(t.balance()).isEqualByComparingTo("18745.02");
    }

    @Test
    void generalDiscountAppliesOnNetNotGross() {
        var a = QuotationCalculator.line(d("1000"), 2, "PERCENT", d("10"), null); // 2000 − 200 = 1800
        var b = QuotationCalculator.line(d("500"), 1, null, null, null);           // 500
        var t = QuotationCalculator.totals(List.of(a, b), "PERCENT", d("10"), d("300"), d("100"), true, d("16"), d("50"));
        assertThat(t.productsSubtotal()).isEqualByComparingTo("2500.00");
        assertThat(t.lineDiscounts()).isEqualByComparingTo("200.00");
        assertThat(t.generalDiscount()).isEqualByComparingTo("230.00"); // 10% de 2,300
        assertThat(t.taxBase()).isEqualByComparingTo("2470.00");       // 2,070 + 300 + 100
        assertThat(t.tax()).isEqualByComparingTo("395.20");
        assertThat(t.total()).isEqualByComparingTo("2865.20");
    }

    @Test
    void untaxedCharges() {
        var a = QuotationCalculator.line(d("1000"), 1, null, null, null);
        var t = QuotationCalculator.totals(List.of(a), null, null, d("200"), BigDecimal.ZERO, false, d("16"), d("0"));
        assertThat(t.taxBase()).isEqualByComparingTo("1000.00");
        assertThat(t.total()).isEqualByComparingTo("1360.00");
    }

    @Test
    void amountDiscountCannotExceed() {
        var a = QuotationCalculator.line(d("100"), 1, null, null, null);
        assertThatThrownBy(() -> QuotationCalculator.totals(List.of(a), "AMOUNT", d("101"), BigDecimal.ZERO, BigDecimal.ZERO, true, d("16"), d("60")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> QuotationCalculator.line(d("100"), 1, "PERCENT", d("101"), null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> QuotationCalculator.line(d("100"), 1, "AMOUNT", d("-1"), null)).isInstanceOf(ApiException.class);
    }

    @Test
    void costsAccumulate() {
        var a = QuotationCalculator.line(d("1500"), 2, null, null, d("1000"));
        var b = QuotationCalculator.line(d("800"), 1, null, null, d("500.555"));
        var t = QuotationCalculator.totals(List.of(a, b), null, null, BigDecimal.ZERO, BigDecimal.ZERO, true, d("16"), d("60"));
        assertThat(t.totalCost()).isEqualByComparingTo("2500.56");
    }
}
