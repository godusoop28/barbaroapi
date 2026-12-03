package com.barbaro.api.documents;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Elementos visibles en el PDF (lista blanca explícita). Los costos, factores, márgenes y datos internos
 * NUNCA se imprimen, independientemente de estas opciones.
 */
public record PdfOptions(Boolean logo, Boolean whatsapp, Boolean photos, Boolean category, Boolean measures, Boolean materials,
                         Boolean manufacturingTime, Boolean freight, Boolean packaging, Boolean conditions, Boolean notes,
                         Boolean paymentHistory, Boolean paymentDetails) {

    public static PdfOptions defaults() {
        return new PdfOptions(true, true, true, true, true, false, true, true, true, true, true, true, true);
    }

    /** Completa los valores no indicados con los predeterminados. */
    public PdfOptions merged() {
        PdfOptions d = defaults();
        return new PdfOptions(or(logo, d.logo), or(whatsapp, d.whatsapp), or(photos, d.photos), or(category, d.category),
                or(measures, d.measures), or(materials, d.materials), or(manufacturingTime, d.manufacturingTime),
                or(freight, d.freight), or(packaging, d.packaging), or(conditions, d.conditions), or(notes, d.notes),
                or(paymentHistory, d.paymentHistory), or(paymentDetails, d.paymentDetails));
    }

    public boolean on(Boolean b) {
        return Boolean.TRUE.equals(b);
    }

    private static Boolean or(Boolean v, Boolean d) {
        return v == null ? d : v;
    }

    public static PdfOptions parse(ObjectMapper mapper, String json) {
        if (json == null || json.isBlank()) return defaults();
        try {
            return mapper.readValue(json, PdfOptions.class).merged();
        } catch (Exception e) {
            return defaults();
        }
    }

    public String toJson(ObjectMapper mapper) {
        try {
            return mapper.writeValueAsString(merged());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
