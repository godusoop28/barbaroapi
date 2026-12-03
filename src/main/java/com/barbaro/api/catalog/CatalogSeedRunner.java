package com.barbaro.api.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Comando interno de carga del catálogo. Desactivado por omisión; nunca se ejecuta sin activarlo.
 *
 * <pre>
 *   --barbaro.catalog-seed.enabled=true          activa el comando
 *   --barbaro.catalog-seed.dir=data/catalog      carpeta con los JSON e imágenes
 *   --barbaro.catalog-seed.dry-run=true          (predeterminado) simula y revierte
 *   --barbaro.catalog-seed.batch=first|all       primera tanda (predeterminado) o catálogo completo
 *   --barbaro.catalog-seed.upload-images=false   sube fotografías al almacenamiento configurado (Cloudinary en prod)
 *   --barbaro.catalog-seed.confirm=CARGAR-CATALOGO   obligatorio para una carga real (dry-run=false)
 *   --barbaro.catalog-seed.exit=false            true = termina la aplicación al acabar (uso por línea de comandos)
 * </pre>
 * El reporte se escribe en &lt;dir&gt;/reports/ y en el log.
 */
@Component
@Order(100)
@ConditionalOnProperty(name = "barbaro.catalog-seed.enabled", havingValue = "true")
public class CatalogSeedRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(CatalogSeedRunner.class);
    public static final String CONFIRMATION = "CARGAR-CATALOGO";

    private final CatalogSeedService seed;
    private final ApplicationContext context;
    private final ObjectMapper mapper;
    private final String dir;
    private final boolean dryRun;
    private final String batch;
    private final boolean uploadImages;
    private final String confirm;
    private final boolean exit;

    public CatalogSeedRunner(CatalogSeedService seed, ApplicationContext context, ObjectMapper mapper,
                             @Value("${barbaro.catalog-seed.dir:data/catalog}") String dir,
                             @Value("${barbaro.catalog-seed.dry-run:true}") boolean dryRun,
                             @Value("${barbaro.catalog-seed.batch:first}") String batch,
                             @Value("${barbaro.catalog-seed.upload-images:false}") boolean uploadImages,
                             @Value("${barbaro.catalog-seed.confirm:}") String confirm,
                             @Value("${barbaro.catalog-seed.exit:false}") boolean exit) {
        this.seed = seed;
        this.context = context;
        this.mapper = mapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
        this.dir = dir;
        this.dryRun = dryRun;
        this.batch = batch;
        this.uploadImages = uploadImages;
        this.confirm = confirm;
        this.exit = exit;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        Path base = Path.of(dir).toAbsolutePath().normalize();
        int code = 0;
        if (!dryRun && !CONFIRMATION.equals(confirm)) {
            log.error("Carga REAL rechazada: agrega --barbaro.catalog-seed.confirm={} para confirmar que está autorizada.", CONFIRMATION);
            code = 2;
        } else if (!Files.isRegularFile(base.resolve("catalog-products.json"))) {
            log.error("No se encontró {}/catalog-products.json", base);
            code = 2;
        } else {
            CatalogSeedService.Batch b = CatalogSeedService.Batch.valueOf(batch.toUpperCase(Locale.ROOT));
            log.info("Carga del catálogo: modo {}, tanda {}, imágenes {}", dryRun ? "SIMULACIÓN" : "REAL", b, uploadImages && !dryRun ? "sí" : "no");
            CatalogSeedService.Report rep = seed.run(base, dryRun, b, uploadImages);
            String json = mapper.writeValueAsString(rep);
            try {
                Path reports = Files.createDirectories(base.resolve("reports"));
                Path out = reports.resolve("seed-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                        + (dryRun ? "-simulacion" : "-real") + ".json");
                Files.writeString(out, json);
                log.info("Reporte escrito en {}", out);
            } catch (Exception e) {
                log.warn("No se pudo escribir el reporte en disco ({}); se muestra en el log.", e.getMessage());
            }
            log.info("Resultado de la carga del catálogo:\n{}", json);
            code = rep.status.equals("FAILED") ? 1 : 0;
        }
        if (exit) {
            int finalCode = code;
            System.exit(SpringApplication.exit(context, () -> finalCode));
        }
    }
}
