package com.barbaro.api.catalog;

import com.barbaro.api.pricing.PricingService;
import com.barbaro.api.products.ProductMaterialRepository;
import com.barbaro.api.products.ProductRepository;
import com.barbaro.api.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Carga del catálogo real (data/catalog): simulación, carga, idempotencia y conservación de datos existentes. */
class CatalogSeedIntegrationTest extends IntegrationTest {
    private static final Path DIR = Path.of("data/catalog");

    @Autowired CatalogSeedService seed;
    @Autowired JdbcTemplate jdbc;
    @Autowired ProductRepository products;
    @Autowired ProductMaterialRepository composition;
    @Autowired PricingService pricing;

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void dryRunRollsBackEverything() {
        int productsBefore = count("select count(*) from products");
        int materialsBefore = count("select count(*) from materials");
        CatalogSeedService.Report rep = seed.run(DIR, true, CatalogSeedService.Batch.FIRST, true);

        assertThat(rep.status).isEqualTo("DRY_RUN_ROLLED_BACK");
        assertThat(rep.errors).isEmpty();
        assertThat(rep.count("products", "created")).isEqualTo(97);   // 98 de la primera tanda menos SOF-001-3P (ya existe en los datos de prueba)
        assertThat(rep.count("products", "matched")).isEqualTo(1);
        assertThat(count("select count(*) from products")).isEqualTo(productsBefore);
        assertThat(count("select count(*) from materials")).isEqualTo(materialsBefore);
        assertThat(count("select count(*) from catalog_price_references")).isZero();
        assertThat(count("select count(*) from stored_files")).isZero();      // la simulación no sube imágenes
        assertThat(count("select count(*) from catalog_seed_runs")).isZero();
    }

    @Test
    void realLoadIsIdempotentAndKeepsExistingData() {
        var existing = products.findByBaseCode("SOF-001-3P").orElseThrow();
        BigDecimal existingLength = existing.getLength();
        int existingComposition = composition.findByProductIdOrderBySortOrderAscIdAsc(existing.getId()).size();
        int quotationsBefore = count("select count(*) from quotations");
        int customersBefore = count("select count(*) from customers");

        CatalogSeedService.Report first = seed.run(DIR, false, CatalogSeedService.Batch.FIRST, true);
        assertThat(first.status).isEqualTo("OK");
        assertThat(first.errors).isEmpty();
        assertThat(count("select count(*) from categories")).isEqualTo(16);
        assertThat(count("select count(*) from material_types where active")).isEqualTo(11);   // 10 del catálogo + «Cantera» (V14, estructura sin variedades)
        assertThat(count("select count(*) from catalog_material_sources")).isEqualTo(93);
        assertThat(count("select count(*) from catalog_product_sources")).isEqualTo(98);
        assertThat(count("select count(*) from catalog_seed_runs")).isEqualTo(1);

        // Precio ambiguo conservado sin corregir
        assertThat(count("""
                select count(*) from catalog_price_references r join products p on p.id = r.product_id
                where p.base_code = 'SOF-007-2P' and r.material_condition = 'PIEL SINTÉTICA'
                  and r.reference_price_mxn is null and r.verification_status = 'PENDING_CONFIRMATION' and r.original_text like '%$37,00%'""")).isEqualTo(1);
        // SOF-003: alternativas de madera, no suma de materiales; sin composición de fabricación inventada
        var sof003 = products.findByBaseCode("SOF-003-2P").orElseThrow();
        assertThat(count("select count(*) from catalog_product_materials where product_id = ? and alternative_group = 'MADERA'", sof003.getId())).isEqualTo(3);
        assertThat(composition.findByProductIdOrderBySortOrderAscIdAsc(sof003.getId())).isEmpty();
        assertThat(sof003.getLength()).isEqualByComparingTo("2.20");
        assertThat(sof003.getDimensionUnit()).isEqualTo("m");
        assertThat(sof003.isCustomDimensionsEnabled()).isTrue();
        assertThat(sof003.getSupplierReferenceCost()).isNull();       // el precio publicado nunca se usa como costo
        // Sin costos configurados: el sistema no calcula un precio (no muestra $0)
        var summary = pricing.summary(sof003, java.util.List.of());
        assertThat(summary.valid()).isFalse();
        // Materiales nuevos con precio pendiente (NULL), nunca cero
        assertThat(count("select count(*) from materials m join catalog_material_sources s on s.material_id = m.id where m.unit_price is not null")).isZero();
        // Fotografías: una por modelo, reutilizada entre presentaciones; vinculadas
        assertThat(count("select count(*) from product_images pi join products p on p.id = pi.product_id where p.base_code like 'SOF-001-%'")).isEqualTo(1);
        assertThat(count("select count(*) from stored_files where not linked")).isZero();
        int files = count("select count(*) from stored_files");

        // El producto existente no se modificó
        var after = products.findByBaseCode("SOF-001-3P").orElseThrow();
        assertThat(after.getLength()).isEqualByComparingTo(existingLength);
        assertThat(after.getDimensionUnit()).isEqualTo(existing.getDimensionUnit());
        assertThat(composition.findByProductIdOrderBySortOrderAscIdAsc(after.getId())).hasSize(existingComposition);
        // No se crean operaciones ficticias
        assertThat(count("select count(*) from quotations")).isEqualTo(quotationsBefore);
        assertThat(count("select count(*) from customers")).isEqualTo(customersBefore);
        assertThat(count("select count(*) from orders")).isZero();

        // Segunda ejecución: nada nuevo
        jdbc.update("update materials set unit_price = 123 where name = 'Encino medio'");   // edición de un usuario
        CatalogSeedService.Report second = seed.run(DIR, false, CatalogSeedService.Batch.FIRST, true);
        assertThat(second.status).isEqualTo("OK");
        assertThat(second.count("products", "created")).isZero();
        assertThat(second.count("materials", "created")).isZero();
        assertThat(second.count("price_references", "created")).isZero();
        assertThat(second.count("price_references", "matched")).isEqualTo(first.count("price_references", "created"));
        assertThat(count("select count(*) from stored_files")).isEqualTo(files);
        assertThat(jdbc.queryForObject("select unit_price from materials where name = 'Encino medio'", BigDecimal.class)).isEqualByComparingTo("123");
        assertThat(count("select count(*) from commercial_terms where title = 'Cuidados'")).isEqualTo(1);
    }

    @Test
    void laterLoadWithImagesAddsMissingPhotosOnlyToSeededRecords() {
        int existingImages = count("select count(*) from product_images pi join products p on p.id = pi.product_id where p.base_code = 'SOF-001-3P'");
        CatalogSeedService.Report noImages = seed.run(DIR, false, CatalogSeedService.Batch.FIRST, false);
        assertThat(noImages.status).isEqualTo("OK");
        assertThat(count("select count(*) from stored_files")).isZero();

        CatalogSeedService.Report withImages = seed.run(DIR, false, CatalogSeedService.Batch.FIRST, true);
        assertThat(withImages.status).isEqualTo("OK");
        assertThat(withImages.errors).isEmpty();
        assertThat(withImages.count("products", "created")).isZero();
        assertThat(withImages.count("product_images", "linked_existing")).isPositive();
        assertThat(withImages.count("materials", "image_linked_existing")).isPositive();
        assertThat(count("select count(*) from product_images pi join products p on p.id = pi.product_id where p.base_code = 'SOF-001-2P'")).isEqualTo(1);
        // El producto que existía antes de la carga no recibe fotografías
        assertThat(count("select count(*) from product_images pi join products p on p.id = pi.product_id where p.base_code = 'SOF-001-3P'")).isEqualTo(existingImages);
        assertThat(count("select count(*) from stored_files where not linked")).isZero();

        int files = count("select count(*) from stored_files");
        CatalogSeedService.Report again = seed.run(DIR, false, CatalogSeedService.Batch.FIRST, true);
        assertThat(again.count("product_images", "linked_existing")).isZero();
        assertThat(count("select count(*) from stored_files")).isEqualTo(files);
    }

    @Test
    void fullCatalogLoadsEveryExtractedProduct() {
        CatalogSeedService.Report rep = seed.run(DIR, false, CatalogSeedService.Batch.ALL, false);
        assertThat(rep.status).isEqualTo("OK");
        assertThat(count("select count(*) from catalog_product_sources")).isEqualTo(236);
        assertThat(rep.count("product_images", "pending_upload")).isPositive();   // sin subir imágenes: quedan pendientes
        assertThat(count("select count(*) from stored_files")).isZero();
    }
}
