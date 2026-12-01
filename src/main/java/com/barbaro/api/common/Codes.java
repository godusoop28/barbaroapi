package com.barbaro.api.common;

import java.text.Normalizer;
import java.util.Locale;

/** Normalización de códigos comerciales: mayúsculas, sin acentos, sin espacios, guiones simples. */
public final class Codes {
    private Codes() {}

    public static String normalize(String raw) {
        if (raw == null) return null;
        String s = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        s = s.toUpperCase(Locale.ROOT).replaceAll("[\\s_/]+", "-").replaceAll("[^A-Z0-9.-]", "").replaceAll("-{2,}", "-");
        return s.replaceAll("^-|-$", "");
    }

    /** Código de segmento (sin guiones): para prefijos de categoría, tamaños y opciones. */
    public static String segment(String raw) {
        String s = normalize(raw);
        return s == null ? null : s.replace("-", "").replace(".", "");
    }

    /** Patrón LIKE seguro (escapa comodines) en minúsculas. */
    public static String like(String term) {
        if (term == null || term.isBlank()) return null;
        String escaped = term.trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }

    public static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
