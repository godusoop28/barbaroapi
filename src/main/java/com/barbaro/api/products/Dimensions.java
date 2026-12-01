package com.barbaro.api.products;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Texto de medidas legible: sólo se muestran las dimensiones capturadas. */
public final class Dimensions {
    private Dimensions() {}

    public static String text(BigDecimal length, BigDecimal width, BigDecimal depth, BigDecimal height, BigDecimal diameter,
                              String unit, String special) {
        List<String> parts = new ArrayList<>();
        if (diameter != null) parts.add("Ø " + fmt(diameter));
        if (length != null) parts.add("L " + fmt(length));
        if (width != null) parts.add("An " + fmt(width));
        if (depth != null) parts.add("P " + fmt(depth));
        if (height != null) parts.add("Al " + fmt(height));
        String base = parts.isEmpty() ? "" : String.join(" × ", parts) + " " + (unit == null ? "cm" : unit);
        if (special != null && !special.isBlank()) base = base.isEmpty() ? special.trim() : base + " · " + special.trim();
        return base.isEmpty() ? null : base;
    }

    public static String forSize(Product p, ProductSize s) {
        if (s != null && (s.getLength() != null || s.getWidth() != null || s.getDepth() != null || s.getHeight() != null || s.getDiameter() != null)) {
            return text(s.getLength(), s.getWidth(), s.getDepth(), s.getHeight(), s.getDiameter(), p.getDimensionUnit(), null);
        }
        return text(p.getLength(), p.getWidth(), p.getDepth(), p.getHeight(), p.getDiameter(), p.getDimensionUnit(), p.getSpecialDimensions());
    }

    private static String fmt(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }
}
