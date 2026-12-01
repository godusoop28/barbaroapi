package com.barbaro.api.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Política única de redondeo del sistema (documentada en docs/MOTOR_PRECIOS.md):
 * <ul>
 *   <li>Cálculos intermedios: escala 4, HALF_UP.</li>
 *   <li>Importes comerciales (precio unitario, partidas, descuentos, IVA, totales): escala 2, HALF_UP.</li>
 *   <li>Porcentajes y consumos: hasta 4–6 decimales sin redondeo comercial.</li>
 * </ul>
 */
public final class Money {
    public static final int INTERNAL_SCALE = 4;
    public static final int MONEY_SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;
    public static final BigDecimal HUNDRED = new BigDecimal("100");

    private Money() {}

    public static BigDecimal zero() { return BigDecimal.ZERO.setScale(MONEY_SCALE, ROUNDING); }

    public static BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    public static BigDecimal internal(BigDecimal v) { return nz(v).setScale(INTERNAL_SCALE, ROUNDING); }

    public static BigDecimal money(BigDecimal v) { return nz(v).setScale(MONEY_SCALE, ROUNDING); }

    /** v × pct / 100 con escala interna. */
    public static BigDecimal percentOf(BigDecimal v, BigDecimal pct) {
        return nz(v).multiply(nz(pct)).divide(HUNDRED, INTERNAL_SCALE + 4, ROUNDING).setScale(INTERNAL_SCALE, ROUNDING);
    }

    public static boolean isPositive(BigDecimal v) { return v != null && v.signum() > 0; }
}
