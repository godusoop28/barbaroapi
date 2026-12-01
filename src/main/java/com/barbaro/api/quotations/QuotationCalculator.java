package com.barbaro.api.quotations;

import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Totales de una cotización (función pura). Política:
 * <ul>
 *   <li>Partida: importe = round2(precio unitario × cantidad); descuento de partida sobre ese importe.</li>
 *   <li>Descuento general: sobre la suma neta de partidas (después de sus descuentos), nunca sobre el bruto,
 *       para no aplicar dos veces el mismo descuento.</li>
 *   <li>Flete y embalaje: un solo importe por documento (no se suman otra vez los de cada partida).</li>
 *   <li>Base de IVA = productos netos − descuento general + (flete + embalaje si son gravables).</li>
 *   <li>IVA = round2(base × tasa). Total = productos netos − descuento general + flete + embalaje + IVA.</li>
 *   <li>Anticipo = round2(total × % anticipo). Saldo posterior = total − anticipo.</li>
 * </ul>
 */
public final class QuotationCalculator {
    private QuotationCalculator() {}

    public record LineResult(BigDecimal gross, BigDecimal discount, BigDecimal net, BigDecimal totalCost) {}

    public record Totals(BigDecimal productsSubtotal, BigDecimal lineDiscounts, BigDecimal generalDiscount, BigDecimal freight,
                         BigDecimal packaging, BigDecimal taxBase, BigDecimal tax, BigDecimal total, BigDecimal advance,
                         BigDecimal balance, BigDecimal totalCost) {}

    public static LineResult line(BigDecimal unitPrice, int qty, String discountType, BigDecimal discountValue, BigDecimal unitCost) {
        if (qty < 1) throw ApiException.field("items", "La cantidad debe ser al menos 1.");
        BigDecimal gross = Money.money(unitPrice.multiply(BigDecimal.valueOf(qty)));
        BigDecimal discount = discount(gross, discountType, discountValue, "items");
        BigDecimal cost = unitCost == null ? null : Money.money(unitCost.multiply(BigDecimal.valueOf(qty)));
        return new LineResult(gross, discount, gross.subtract(discount), cost);
    }

    public static Totals totals(List<LineResult> lines, String generalType, BigDecimal generalValue, BigDecimal freight,
                                BigDecimal packaging, boolean chargesTaxable, BigDecimal taxRate, BigDecimal advancePercent) {
        BigDecimal subtotal = Money.zero(), lineDisc = Money.zero(), cost = Money.zero();
        for (LineResult l : lines) {
            subtotal = subtotal.add(l.gross());
            lineDisc = lineDisc.add(l.discount());
            if (l.totalCost() != null) cost = cost.add(l.totalCost());
        }
        BigDecimal productsNet = subtotal.subtract(lineDisc);
        BigDecimal general = discount(productsNet, generalType, generalValue, "generalDiscountValue");
        BigDecimal f = Money.money(freight);
        BigDecimal p = Money.money(packaging);
        if (f.signum() < 0 || p.signum() < 0) throw ApiException.field("freightAmount", "El flete y el embalaje no pueden ser negativos.");
        BigDecimal afterDiscount = productsNet.subtract(general);
        BigDecimal taxBase = afterDiscount.add(chargesTaxable ? f.add(p) : BigDecimal.ZERO);
        BigDecimal tax = Money.money(taxBase.multiply(Money.nz(taxRate)).divide(Money.HUNDRED, 10, RoundingMode.HALF_UP));
        BigDecimal total = afterDiscount.add(f).add(p).add(tax);
        BigDecimal advance = Money.money(total.multiply(Money.nz(advancePercent)).divide(Money.HUNDRED, 10, RoundingMode.HALF_UP));
        return new Totals(subtotal, lineDisc, general, f, p, taxBase, tax, total, advance, total.subtract(advance), cost);
    }

    static BigDecimal discount(BigDecimal base, String type, BigDecimal value, String field) {
        if (type == null || value == null || value.signum() == 0) return Money.zero();
        if (value.signum() < 0) throw ApiException.field(field, "El descuento no puede ser negativo.");
        BigDecimal d;
        if ("PERCENT".equals(type)) {
            if (value.compareTo(Money.HUNDRED) > 0) throw ApiException.field(field, "El descuento no puede ser mayor a 100%.");
            d = Money.money(base.multiply(value).divide(Money.HUNDRED, 10, RoundingMode.HALF_UP));
        } else if ("AMOUNT".equals(type)) {
            d = Money.money(value);
        } else {
            throw ApiException.field(field, "Tipo de descuento no válido.");
        }
        if (d.compareTo(base) > 0) throw ApiException.field(field, "El descuento no puede ser mayor al importe.");
        return d;
    }
}
