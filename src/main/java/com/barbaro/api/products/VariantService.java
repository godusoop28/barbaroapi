package com.barbaro.api.products;

import com.barbaro.api.pricing.ConfigurationLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Variantes bajo demanda: una configuración sólo se persiste cuando se usa (p. ej. al agregarla a
 * una cotización). Nunca se generan todas las combinaciones posibles.
 * <p>
 * Concurrencia: INSERT ... ON CONFLICT DO NOTHING + lectura por llave, de modo que dos usuarios que
 * cotizan la misma configuración al mismo tiempo obtienen la misma variante sin duplicados.
 * Si el código comercial ya pertenece a otra configuración (opciones con el mismo código), se añade
 * un sufijo numérico determinista (-2, -3...).
 */
@Service
public class VariantService {
    private final ProductVariantRepository variants;
    private final JdbcTemplate jdbc;

    public VariantService(ProductVariantRepository variants, JdbcTemplate jdbc) {
        this.variants = variants;
        this.jdbc = jdbc;
    }

    @Transactional
    public ProductVariant getOrCreate(ConfigurationLoader.Loaded l) {
        Long productId = l.product().getId();
        var existing = variants.findByProductIdAndConfigKey(productId, l.configKey());
        if (existing.isPresent()) {
            ProductVariant v = existing.get();
            // Si cambió la nomenclatura, la variante adopta el código vigente; los documentos históricos
            // conservan el código con el que se emitieron (snapshot en cada partida).
            if (!v.getConfigCode().equals(l.configCode()) && variants.findByConfigCode(l.configCode()).isEmpty()) {
                v.setConfigCode(l.configCode());
                variants.save(v);
            }
            return v;
        }
        Long sizeId = l.size() == null ? null : l.size().getId();
        for (int attempt = 1; attempt <= 20; attempt++) {
            String code = attempt == 1 ? l.configCode() : l.configCode() + "-" + attempt;
            jdbc.update("""
                    insert into product_variants (product_id, size_id, config_key, config_code, created_at)
                    values (?, ?, ?, ?, now()) on conflict do nothing
                    """, productId, sizeId, l.configKey(), code);
            var created = variants.findByProductIdAndConfigKey(productId, l.configKey());
            if (created.isPresent()) {
                ProductVariant v = created.get();
                Integer count = jdbc.queryForObject("select count(*) from variant_option_values where variant_id = ?", Integer.class, v.getId());
                if (count != null && count == 0) {
                    for (ConfigurationLoader.SelectedOption s : l.selected()) {
                        jdbc.update("insert into variant_option_values (variant_id, attribute_id, option_id) values (?, ?, ?) on conflict do nothing",
                                v.getId(), s.attributeId(), s.optionId());
                    }
                }
                return v;
            }
        }
        throw new IllegalStateException("No fue posible generar un código único para la configuración " + l.configCode());
    }

    public List<Object[]> optionValues(Long variantId) {
        return jdbc.query("select attribute_id, option_id from variant_option_values where variant_id = ?",
                (rs, i) -> new Object[]{rs.getLong(1), rs.getLong(2)}, variantId);
    }
}
