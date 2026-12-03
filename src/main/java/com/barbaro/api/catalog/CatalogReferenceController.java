package com.barbaro.api.catalog;

import com.barbaro.api.common.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

/**
 * Consulta (sólo lectura) del origen de un producto en el catálogo publicado: ficha, precios de
 * referencia y materiales mencionados. Estos datos NO participan en el cálculo de precios.
 */
@RestController
@RequestMapping("/api/v1/products/{id}/catalog-source")
@Tag(name = "Productos")
public class CatalogReferenceController {

    public record Source(String document, Integer page, String originalCatalogCode, String presentationLabel, String originalText,
                         String upholstery, List<String> notes, List<String> flags, List<String> pending, String imageNote, Integer batch) {}

    public record PriceReference(Long id, String document, Integer page, String originalCatalogCode, String presentationLabel,
                                 String materialCondition, BigDecimal referencePriceMxn, String originalText, boolean taxIncluded,
                                 String verificationStatus, String sourceNotes) {}

    public record IdentifiedMaterial(Long materialId, String name, String typeName, String role, String alternativeGroup, boolean pricePending) {}

    public record CatalogSource(Source source, List<PriceReference> priceReferences, List<IdentifiedMaterial> identifiedMaterials) {}

    private final JdbcTemplate jdbc;

    public CatalogReferenceController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PRODUCTS_VIEW')")
    @Transactional(readOnly = true)
    @Operation(summary = "Origen del producto en el catálogo publicado (referencias, no costos)")
    public CatalogSource get(@PathVariable Long id) {
        Integer exists = jdbc.queryForObject("select count(*) from products where id = ?", Integer.class, id);
        if (exists == null || exists == 0) throw ApiException.notFound("El producto");
        List<Source> sources = jdbc.query("select * from catalog_product_sources where product_id = ? order by id limit 1", (rs, i) -> new Source(
                rs.getString("source_document"), (Integer) rs.getObject("source_page"), rs.getString("original_catalog_code"),
                rs.getString("presentation_label"), rs.getString("original_text"), rs.getString("upholstery"), lines(rs.getString("notes")),
                lines(rs.getString("flags")), lines(rs.getString("pending")), rs.getString("image_note"), (Integer) rs.getObject("seed_batch")), id);
        List<PriceReference> refs = jdbc.query("select * from catalog_price_references where product_id = ? order by source_page, id", (rs, i) -> new PriceReference(
                rs.getLong("id"), rs.getString("source_document"), (Integer) rs.getObject("source_page"), rs.getString("original_catalog_code"),
                rs.getString("presentation_label"), rs.getString("material_condition"), rs.getBigDecimal("reference_price_mxn"),
                rs.getString("original_text"), rs.getBoolean("tax_included"), rs.getString("verification_status"), rs.getString("source_notes")), id);
        List<IdentifiedMaterial> mats = jdbc.query("""
                select m.id, m.name, t.name as type_name, c.role, c.alternative_group, m.unit_price is null as pending
                from catalog_product_materials c join materials m on m.id = c.material_id join material_types t on t.id = m.material_type_id
                where c.product_id = ? order by c.id""", (rs, i) -> new IdentifiedMaterial(rs.getLong("id"), rs.getString("name"),
                rs.getString("type_name"), rs.getString("role"), rs.getString("alternative_group"), rs.getBoolean("pending")), id);
        return new CatalogSource(sources.isEmpty() ? null : sources.get(0), refs, mats);
    }

    private static List<String> lines(String s) {
        return s == null || s.isBlank() ? List.of() : Arrays.stream(s.split("\n")).filter(x -> !x.isBlank()).toList();
    }
}
