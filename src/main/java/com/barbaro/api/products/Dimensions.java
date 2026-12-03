package com.barbaro.api.products;

import com.barbaro.api.pricing.PricingModel;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Textos legibles de medidas y tiempo de fabricación: sólo se muestran los datos capturados. */
public final class Dimensions {
    private Dimensions() {}

    public static String text(BigDecimal length, BigDecimal width, BigDecimal height, BigDecimal diameter, String unit, String special) {
        List<String> parts = new ArrayList<>();
        if (diameter != null) parts.add("Ø " + fmt(diameter));
        if (length != null) parts.add("L " + fmt(length));
        if (width != null) parts.add("An " + fmt(width));
        if (height != null) parts.add("Al " + fmt(height));
        String base = parts.isEmpty() ? "" : String.join(" × ", parts) + " " + (unit == null ? "cm" : unit);
        if (special != null && !special.isBlank()) base = base.isEmpty() ? special.trim() : base + " · " + special.trim();
        return base.isEmpty() ? null : base;
    }

    public static String of(Product p) {
        return text(p.getLength(), p.getWidth(), p.getHeight(), p.getDiameter(), p.getDimensionUnit(), p.getSpecialDimensions());
    }

    public static String of(PricingModel.Dims d, String unit) {
        if (d == null) return null;
        return text(d.length(), d.width(), d.height(), d.diameter(), unit, null);
    }

    /** Ej. "15 días", "8 a 10 semanas", "2 meses". */
    public static String manufacturingTime(Integer value, Integer max, Product.TimeUnit unit) {
        if (value == null || unit == null) return null;
        boolean range = max != null && max > value;
        int n = range ? max : value;
        String u = switch (unit) {
            case DAYS -> n == 1 ? "día" : "días";
            case WEEKS -> n == 1 ? "semana" : "semanas";
            case MONTHS -> n == 1 ? "mes" : "meses";
        };
        return (range ? value + " a " + max : String.valueOf(value)) + " " + u;
    }

    public static String manufacturingTime(Product p) {
        return manufacturingTime(p.getManufacturingTimeValue(), p.getManufacturingTimeMax(), p.getManufacturingTimeUnit());
    }

    private static String fmt(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }
}
