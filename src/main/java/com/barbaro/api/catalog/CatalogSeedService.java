package com.barbaro.api.catalog;

import com.barbaro.api.files.FileService;
import com.barbaro.api.files.StoredFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Carga controlada del catálogo real (data/catalog) en PostgreSQL. Uso interno de desarrollo:
 * NO hay pantalla de importación.
 *
 * <ul>
 *   <li>Transaccional: todo o nada. En modo simulación (dryRun) ejecuta exactamente las mismas
 *       sentencias y al final revierte la transacción; no sube imágenes.</li>
 *   <li>Idempotente: identifica categorías y tipos por nombre/código, materiales por tipo + nombre y
 *       productos por código. Lo existente no se modifica (se conservan precios, materiales y
 *       configuraciones capturadas por los usuarios); sólo se agregan referencias faltantes.</li>
 *   <li>Los precios publicados se guardan en catalog_price_references: nunca como costo, precio fijo,
 *       costo de proveedor ni regla comercial. No crea cotizaciones, pedidos, pagos, clientes,
 *       proveedores ni usuarios.</li>
 * </ul>
 */
@Service
public class CatalogSeedService {
    private static final Logger log = LoggerFactory.getLogger(CatalogSeedService.class);
    public static final String SOURCE = "CATÁLOGO BARBARO CON PRECIOS.pdf";

    private static final String[][] CATEGORIES = {
            {"SOF", "Sofás"}, {"SAC", "Sillones de acento"}, {"BAN", "Bancas"}, {"TAB", "Taburetes"}, {"SIL", "Sillas"},
            {"BCO", "Bancos"}, {"ESP", "Espejos"}, {"PED", "Pedestales y tótems"}, {"MCE", "Mesas de centro"},
            {"MLA", "Mesas laterales"}, {"COM", "Comedores"}, {"CRE", "Credenzas"}, {"CAM", "Camas"},
            {"ESC", "Escritorios"}, {"CUA", "Cuadros"}, {"BAR", "Barbaritos"}};
    private static final String[][] MATERIAL_TYPES = {
            {"Madera", "MAD", "PZA"}, {"Tela estándar", "TELS", "ML"}, {"Tela premium", "TELP", "ML"}, {"Piel", "PIEL", "M2"},
            {"Tapicería", "TAP", "SRV"}, {"Carpintería", "CARP", "SRV"}, {"Herrería", "HERR", "PZA"}, {"Tejido", "TEJ", "PZA"},
            {"Piedra", "PIED", "M2"}, {"Cristales", "CRIS", "PZA"}};

    /** Textos de condiciones de V7 que eran marcadores (no capturados por usuarios). */
    private static final Map<String, String> V7_PLACEHOLDERS = Map.of(
            "Tiempo de entrega", "Tiempo de fabricación aproximado de 6 a 8 semanas a partir de la confirmación del anticipo. [Pendiente de validar por BÁRBARO]",
            "Anticipo y liquidación", "Para iniciar la fabricación se requiere un anticipo del 60% del total. El saldo se liquida antes de la entrega. [Pendiente de validar por BÁRBARO]",
            "Garantía", "Texto de garantía pendiente de proporcionar por BÁRBARO.",
            "Condiciones de entrega", "Condiciones de entrega pendientes de proporcionar por BÁRBARO.");

    /** Condiciones publicadas en las páginas 174 y 175 del catálogo (texto fiel, en minúsculas). */
    static final List<String[]> CATALOG_TERMS = List.of(
            new String[]{"Anticipo y liquidación",
                    "60% de anticipo para confirmar el pedido. 40% restante deberá liquidarse antes del embarque o entrega del producto. Precios no incluyen IVA."},
            new String[]{"Tiempo de entrega",
                    "Fabricamos sobre pedido. El tiempo estimado de entrega es de 8 a 10 semanas, contadas a partir de la confirmación del anticipo."},
            new String[]{"Condiciones de entrega",
                    "Entrega gratuita dentro de la Zona Metropolitana de Guadalajara, hasta primer nivel. Pisos adicionales, entregas foráneas y maniobras "
                            + "especiales para el ingreso del producto se cotizan por separado. Para envíos a otros estados de la República, Barbaro Interiorismo "
                            + "puede gestionar la paquetería; el costo del envío será cubierto por el cliente y pagado por cobrar al recibir."},
            new String[]{"Garantía",
                    "Los productos cuentan con una garantía limitada de 1 año, aplicable únicamente a defectos de fabricación. La garantía no cubre daños "
                            + "ocasionados por: uso inadecuado, rayones, golpes o despostillamientos; exposición a humedad, luz solar directa o fuentes "
                            + "constantes de calor; limpieza con químicos corrosivos, solventes o productos no recomendados; manipulación, desinstalación o "
                            + "intervención del producto por parte del cliente o terceros; variaciones en materiales naturales con el paso del tiempo."},
            new String[]{"Cuidados",
                    "Evitar exposición directa y prolongada al sol o a fuentes constantes de calor. No utilizar mobiliario de interiores en espacios "
                            + "exteriores o semi-exteriores. Limpiar únicamente con paño seco o ligeramente húmedo."});

    public enum Batch { FIRST, ALL }

    /** Resultado de una ejecución (real o simulada). Las cifras son las sentencias efectivamente ejecutadas. */
    public static class Report {
        public boolean dryRun;
        public String batch;
        public boolean imagesUploaded;
        public String status = "OK";
        public Instant startedAt = Instant.now();
        public Instant finishedAt;
        public final Map<String, Map<String, Integer>> counts = new LinkedHashMap<>();
        public final List<String> created = new ArrayList<>();
        public final List<String> matched = new ArrayList<>();
        public final List<String> conflicts = new ArrayList<>();
        public final List<String> pending = new ArrayList<>();
        public final List<String> errors = new ArrayList<>();

        void inc(String entity, String what) {
            counts.computeIfAbsent(entity, k -> new LinkedHashMap<>()).merge(what, 1, Integer::sum);
        }

        public int count(String entity, String what) {
            return counts.getOrDefault(entity, Map.of()).getOrDefault(what, 0);
        }
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final FileService files;

    public CatalogSeedService(JdbcTemplate jdbc, PlatformTransactionManager txm, ObjectMapper mapper, FileService files) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txm);
        this.mapper = mapper;
        this.files = files;
    }

    public Report run(Path dir, boolean dryRun, Batch batch, boolean uploadImages) {
        Report rep = new Report();
        rep.dryRun = dryRun;
        rep.batch = batch.name();
        rep.imagesUploaded = uploadImages && !dryRun;
        JsonNode products = read(dir.resolve("catalog-products.json"));
        JsonNode materials = read(dir.resolve("catalog-materials.json"));
        JsonNode references = read(dir.resolve("catalog-price-references.json"));
        try {
            tx.executeWithoutResult(status -> {
                checkSchema();
                Map<String, Long> cats = seedCategories(rep);
                Map<String, Long> types = seedMaterialTypes(rep);
                Map<String, Long> mats = seedMaterials(dir, materials, types, rep);
                seedProducts(dir, products, references, cats, mats, batch, rep);
                seedSettings(rep);
                rep.finishedAt = Instant.now();
                if (dryRun) {
                    status.setRollbackOnly();
                } else {
                    jdbc.update("insert into catalog_seed_runs (started_at, finished_at, dry_run, batch, status, summary) values (?, ?, false, ?, 'OK', ?)",
                            java.sql.Timestamp.from(rep.startedAt), java.sql.Timestamp.from(rep.finishedAt), rep.batch, json(rep.counts));
                }
            });
        } catch (RuntimeException e) {
            rep.status = "FAILED";
            rep.errors.add(e.getClass().getSimpleName() + ": " + e.getMessage());
            rep.finishedAt = Instant.now();
            log.error("La carga del catálogo falló y se revirtió por completo", e);
        }
        if (rep.status.equals("OK") && dryRun) rep.status = "DRY_RUN_ROLLED_BACK";
        return rep;
    }

    // ------------------------------------------------------------------------------------------

    private void checkSchema() {
        for (String t : List.of("catalog_price_references", "catalog_product_sources", "catalog_product_materials", "catalog_material_sources", "product_materials")) {
            Boolean exists = jdbc.queryForObject("select to_regclass(?) is not null", Boolean.class, "public." + t);
            if (!Boolean.TRUE.equals(exists)) throw new IllegalStateException("Falta la tabla " + t + ": aplica las migraciones (Flyway V10) antes de cargar.");
        }
    }

    private Map<String, Long> seedCategories(Report rep) {
        Map<String, Long> ids = new HashMap<>();
        int order = 1;
        for (String[] c : CATEGORIES) {
            String code = c[0], name = c[1];
            List<Long> found = jdbc.queryForList(
                    "select id from categories where upper(code) = ? or lower(name) = lower(?) or (? = 'BAR' and lower(name) like 'barbaritos%') order by id",
                    Long.class, code, name, code);
            if (!found.isEmpty()) {
                ids.put(code, found.get(0));
                rep.inc("categories", "matched");
            } else {
                Long id = jdbc.queryForObject("insert into categories (name, code, sort_order) values (?, ?, ?) returning id", Long.class, name, code, order);
                ids.put(code, id);
                rep.inc("categories", "created");
                rep.created.add("Categoría " + code + " · " + name);
            }
            order++;
        }
        return ids;
    }

    private Map<String, Long> seedMaterialTypes(Report rep) {
        Map<String, Long> ids = new HashMap<>();
        int order = 1;
        for (String[] t : MATERIAL_TYPES) {
            List<Long> found = jdbc.queryForList("select id from material_types where lower(name) = lower(?) order by id", Long.class, t[0]);
            if (!found.isEmpty()) {
                ids.put(t[0], found.get(0));
                rep.inc("material_types", "matched");
            } else {
                String code = t[1];
                Integer taken = jdbc.queryForObject("select count(*) from material_types where code = ?", Integer.class, code);
                if (taken != null && taken > 0) code = code + "N";
                Long id = jdbc.queryForObject("insert into material_types (name, code, default_unit, sort_order) values (?, ?, ?, ?) returning id",
                        Long.class, t[0], code, t[2], order);
                ids.put(t[0], id);
                rep.inc("material_types", "created");
                rep.created.add("Tipo de material " + t[0]);
            }
            order++;
        }
        return ids;
    }

    private Map<String, Long> seedMaterials(Path dir, JsonNode data, Map<String, Long> types, Report rep) {
        Map<String, Long> ids = new HashMap<>();
        for (JsonNode m : data.get("materials")) {
            String name = m.get("name").asText();
            String type = m.get("type").asText();
            Long typeId = types.get(type);
            if (typeId == null) throw new IllegalStateException("Tipo de material desconocido: " + type);
            List<Long> found = jdbc.queryForList("select id from materials where material_type_id = ? and lower(name) = lower(?) order by id",
                    Long.class, typeId, name);
            Long id;
            if (!found.isEmpty()) {
                id = found.get(0);
                rep.inc("materials", "matched");
                rep.matched.add("Material existente conservado sin cambios: " + name);
                // Muestra pendiente de una carga anterior del catálogo: se agrega sin tocar nada más.
                if (rep.imagesUploaded && text(m, "image") != null
                        && seededWithoutImage("materials", "catalog_material_sources", "material_id", id,
                        "(select image_file_id from materials where id = ?) is null")) {
                    Long fileId = image(dir, text(m, "image"), StoredFile.Purpose.MATERIAL_IMAGE, rep);
                    jdbc.update("update materials set image_file_id = ? where id = ? and image_file_id is null", fileId, id);
                    jdbc.update("update stored_files set linked = true where id = ?", fileId);
                    rep.inc("materials", "image_linked_existing");
                }
            } else {
                Long fileId = image(dir, text(m, "image"), StoredFile.Purpose.MATERIAL_IMAGE, rep);
                // unit_price NULL = precio pendiente de configurar (nunca $0)
                id = jdbc.queryForObject("insert into materials (name, material_type_id, unit_code, unit_price, currency, active, image_file_id) "
                        + "values (?, ?, ?, null, 'MXN', true, ?) returning id", Long.class, name, typeId, m.get("unit_code").asText(), fileId);
                if (fileId != null) jdbc.update("update stored_files set linked = true where id = ?", fileId);
                rep.inc("materials", "created");
                rep.created.add("Material " + type + " · " + name);
                if (text(m, "image") != null && fileId == null) rep.inc("materials", "image_pending_upload");
            }
            int src = jdbc.update("insert into catalog_material_sources (material_id, source_document, source_page, original_label, unit_confirmed, "
                            + "classification_pending, source_notes) values (?, ?, ?, ?, ?, ?, ?) on conflict (material_id, source_document) do nothing",
                    id, SOURCE, intOrNull(m, "source_page"), text(m, "original_label"), m.path("unit_confirmed").asBoolean(false),
                    m.path("classification_pending").asBoolean(false), text(m, "source_notes"));
            if (src > 0) rep.inc("material_sources", "created");
            ids.put(name.toLowerCase(Locale.ROOT), id);
        }
        Integer pendingPrices = jdbc.queryForObject("select count(*) from materials where unit_price is null and active", Integer.class);
        rep.pending.add("Materiales activos con precio pendiente de configurar: " + pendingPrices);
        return ids;
    }

    private void seedProducts(Path dir, JsonNode data, JsonNode refData, Map<String, Long> cats, Map<String, Long> mats, Batch batch, Report rep) {
        Map<String, List<JsonNode>> refs = new HashMap<>();
        for (JsonNode r : refData.get("references")) refs.computeIfAbsent(r.get("product_code").asText(), k -> new ArrayList<>()).add(r);
        Map<String, Long> imageFiles = new HashMap<>();
        for (JsonNode p : data.get("products")) {
            if (batch == Batch.FIRST && p.get("batch").asInt() != 1) {
                rep.inc("products", "skipped_next_batch");
                continue;
            }
            String code = p.get("code").asText();
            Long catId = cats.get(p.get("category_code").asText());
            List<Long> found = jdbc.queryForList("select id from products where base_code = ?", Long.class, code);
            Long productId;
            boolean isNew = found.isEmpty();
            if (!isNew) {
                productId = found.get(0);
                rep.inc("products", "matched");
                rep.matched.add("Producto existente conservado sin cambios: " + code);
            } else {
                productId = insertProduct(p, code, catId);
                rep.inc("products", "created");
                rep.created.add("Producto " + code);
            }
            // Fotografía: en productos creados por esta carga, o en productos de una carga anterior del catálogo
            // que quedaron sin fotografía (p. ej. cargados antes de configurar Cloudinary). Nunca reemplaza imágenes.
            String imagePath = text(p, "image");
            boolean missingSeedImage = !isNew && rep.imagesUploaded
                    && seededWithoutImage("products", "catalog_product_sources", "product_id", productId,
                    "not exists (select 1 from product_images pi where pi.product_id = ?)");
            if ((isNew || missingSeedImage) && imagePath != null) {
                Long fileId = imageFiles.containsKey(imagePath) ? imageFiles.get(imagePath) : image(dir, imagePath, StoredFile.Purpose.PRODUCT_IMAGE, rep);
                if (fileId != null) {
                    imageFiles.put(imagePath, fileId);
                    jdbc.update("insert into product_images (product_id, file_id, sort_order, is_main, caption) values (?, ?, 0, true, ?)",
                            productId, fileId, truncate("Fotografía del catálogo, p. " + p.get("page").asInt(), 200));
                    jdbc.update("update stored_files set linked = true where id = ?", fileId);
                    rep.inc("product_images", isNew ? "linked" : "linked_existing");
                } else {
                    rep.inc("product_images", "pending_upload");
                }
            }
            int src = jdbc.update("insert into catalog_product_sources (product_id, source_document, source_page, original_catalog_code, presentation_label, "
                            + "original_text, upholstery, notes, flags, pending, image_note, seed_batch) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                            + "on conflict (product_id, source_document) do nothing",
                    productId, SOURCE, p.get("page").asInt(), text(p, "original_catalog_code"), text(p, "presentation_label"),
                    truncate(join(p.get("original_text"), "\n"), 2000), text(p, "upholstery"), truncate(join(p.get("notes"), "\n"), 2000),
                    truncate(join(p.get("flags"), "\n"), 4000), truncate(join(p.get("pending"), "\n"), 1000), text(p, "image_note"), p.get("batch").asInt());
            if (src > 0) rep.inc("product_sources", "created");
            for (JsonNode r : refs.getOrDefault(code, List.of())) {
                BigDecimal price = r.get("reference_price_mxn").isNull() ? null : r.get("reference_price_mxn").decimalValue();
                int n = jdbc.update("insert into catalog_price_references (product_id, source_document, source_page, original_catalog_code, presentation_label, "
                                + "material_condition, reference_price_mxn, original_text, tax_included, verification_status, source_notes) "
                                + "values (?, ?, ?, ?, ?, ?, ?, ?, false, ?, ?) on conflict do nothing",
                        productId, SOURCE, r.get("source_page").asInt(), text(r, "original_catalog_code"), text(r, "presentation_label"),
                        text(r, "material_condition"), price, r.get("original_text").asText(), r.get("verification_status").asText(), text(r, "source_notes"));
                rep.inc("price_references", n > 0 ? "created" : "matched");
                if (price == null && n > 0) rep.pending.add("Precio de catálogo pendiente de confirmación: " + code + " · " + r.get("original_text").asText());
            }
            for (JsonNode m : p.get("materials_identified")) {
                Long materialId = mats.get(m.get("material").asText().toLowerCase(Locale.ROOT));
                if (materialId == null) {
                    rep.conflicts.add(code + ": material identificado sin registro «" + m.get("material").asText() + "»");
                    continue;
                }
                int n = jdbc.update("insert into catalog_product_materials (product_id, material_id, role, alternative_group, source_page) values (?, ?, ?, ?, ?) "
                        + "on conflict (product_id, material_id) do nothing", productId, materialId, text(m, "role"), text(m, "alternative_group"), p.get("page").asInt());
                if (n > 0) rep.inc("product_material_references", "created");
            }
            Integer composition = jdbc.queryForObject("select count(*) from product_materials where product_id = ?", Integer.class, productId);
            if (composition == null || composition == 0) rep.inc("products", "pending_cost_configuration");
        }
    }

    private Long insertProduct(JsonNode p, String code, Long catId) {
        JsonNode d = p.get("dimensions");
        JsonNode custom = p.get("custom_dimensions");
        JsonNode mf = p.get("manufacturing");
        boolean customOn = custom != null && !custom.isNull() && custom.path("enabled").asBoolean(false);
        String special = d.path("axes_confirmed").asBoolean(false) || d.get("text").isNull() ? null
                : "Medidas publicadas: " + d.get("text").asText() + " (ejes por confirmar)";
        if (d.get("length").isNull() && d.get("width").isNull() && d.get("diameter").isNull() && !d.get("text").isNull())
            special = d.get("text").asText();
        String notes = "Registro inicial desde «" + SOURCE + "», página " + p.get("page").asInt() + " (" + p.get("original_catalog_code").asText()
                + ", " + p.get("presentation_label").asText() + "). Pendiente de configurar materiales, cantidades y costos.";
        return jdbc.queryForObject("insert into products (base_code, name, category_id, active, internal_notes, dimension_unit, length, width, height, diameter, "
                        + "special_dimensions, manufacturing_time_value, manufacturing_time_max, manufacturing_time_unit, custom_dimensions_enabled, "
                        + "reference_dimension, adjustment_method, reference_cost_source) values (?, null, ?, true, ?, 'm', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PROPORTIONAL', 'MATERIALS') returning id",
                Long.class, code, catId, truncate(notes, 2000), dec(d, "length"), dec(d, "width"), dec(d, "height"), dec(d, "diameter"),
                special == null ? null : truncate(special, 500), mf.get("value").asInt(), mf.get("max").asInt(), mf.get("unit").asText(), customOn,
                customOn ? custom.get("reference_dimension").asText() : null);
    }

    private void seedSettings(Report rep) {
        Map<String, Object> s = jdbc.queryForMap("select trade_name, email, currency, tax_rate, advance_percent from company_settings where id = 1");
        String trade = (String) s.get("trade_name");
        if (trade == null || trade.isBlank() || trade.equalsIgnoreCase("BÁRBARO Interiorismo") || trade.equals("Bárbaro Interiorismo")) {
            jdbc.update("update company_settings set trade_name = 'Barbaro Interiorismo', updated_at = now() where id = 1");
            rep.inc("settings", "updated");
        } else if (!trade.equals("Barbaro Interiorismo")) {
            rep.conflicts.add("Nombre comercial capturado «" + trade + "» se conserva (catálogo: Barbaro Interiorismo).");
        }
        String email = (String) s.get("email");
        if (email == null || email.isBlank()) {
            jdbc.update("update company_settings set email = 'hola@barbarointeriorismo.com', updated_at = now() where id = 1");
            rep.inc("settings", "updated");
        } else if (!email.equalsIgnoreCase("hola@barbarointeriorismo.com")) {
            rep.conflicts.add("Correo capturado «" + email + "» se conserva (catálogo: hola@barbarointeriorismo.com).");
        }
        if (!"MXN".equals(String.valueOf(s.get("currency")).trim())) rep.conflicts.add("La moneda configurada no es MXN; se conserva.");
        if (((BigDecimal) s.get("tax_rate")).compareTo(new BigDecimal("16")) != 0) rep.conflicts.add("La tasa de IVA configurada no es 16%; se conserva.");
        if (((BigDecimal) s.get("advance_percent")).compareTo(new BigDecimal("60")) != 0) rep.conflicts.add("El anticipo configurado no es 60%; se conserva.");

        int order = 1;
        for (String[] t : CATALOG_TERMS) {
            // Coincidencia exacta primero; después títulos que contienen el nombre (ej. «Fabricación y tiempo de entrega»)
            List<Map<String, Object>> found = jdbc.queryForList("select id, body from commercial_terms where lower(title) = lower(?) "
                    + "or lower(title) like '%' || lower(?) || '%' order by (lower(title) = lower(?)) desc, id", t[0], t[0], t[0]);
            if (found.isEmpty()) {
                jdbc.update("insert into commercial_terms (title, body, sort_order, active) values (?, ?, ?, true)", t[0], t[1], order);
                rep.inc("commercial_terms", "created");
            } else {
                String body = (String) found.get(0).get("body");
                if (body.equals(t[1])) {
                    rep.inc("commercial_terms", "matched");
                } else if (body.equals(V7_PLACEHOLDERS.get(t[0]))) {
                    jdbc.update("update commercial_terms set body = ?, updated_at = now(), version = version + 1 where id = ?", t[1], found.get(0).get("id"));
                    rep.inc("commercial_terms", "replaced_placeholder");
                } else {
                    rep.inc("commercial_terms", "kept_user_text");
                    rep.conflicts.add("Condición «" + t[0] + "» editada por un usuario: se conserva su texto (el catálogo publica otro).");
                }
            }
            order++;
        }
        for (Map<String, Object> t : jdbc.queryForList("select title from commercial_terms where active and body like '%[Pendiente de validar por BÁRBARO]%'"))
            rep.pending.add("Condición comercial sin texto oficial en el catálogo (sigue pendiente de validar): " + t.get("title"));
    }

    // ------------------------------------------------------------------------------------------

    /**
     * true si el registro fue CREADO por una carga anterior de este catálogo (la fuente se insertó en la misma transacción,
     * por lo que comparte created_at) y además cumple la condición (sin imagen). Los registros que ya existían antes de la
     * carga sólo recibieron la referencia de catálogo y no se modifican.
     */
    private boolean seededWithoutImage(String table, String sourceTable, String idColumn, Long id, String noImageCondition) {
        Boolean r = jdbc.queryForObject("select exists (select 1 from " + table + " e join " + sourceTable + " s on s." + idColumn + " = e.id "
                + "where e.id = ? and s.source_document = ? and s.created_at = e.created_at) and " + noImageCondition,
                Boolean.class, id, SOURCE, id);
        return Boolean.TRUE.equals(r);
    }

    private Long image(Path dir, String rel, StoredFile.Purpose purpose, Report rep) {
        if (rel == null) return null;
        Path file = dir.resolve("images").resolve(rel).normalize();
        if (!file.startsWith(dir.resolve("images").normalize()) || !Files.isRegularFile(file)) {
            rep.errors.add("No existe la imagen " + rel);
            throw new IllegalStateException("No existe la imagen " + rel);
        }
        if (!rep.imagesUploaded) return null;
        try {
            return files.storeCatalogImage(Files.readAllBytes(file), rel, purpose).id();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private JsonNode read(Path p) {
        try {
            return mapper.readTree(Files.readString(p));
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer " + p, e);
        }
    }

    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String text(JsonNode n, String f) {
        JsonNode v = n.get(f);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static Integer intOrNull(JsonNode n, String f) {
        JsonNode v = n.get(f);
        return v == null || v.isNull() ? null : v.asInt();
    }

    private static BigDecimal dec(JsonNode n, String f) {
        JsonNode v = n.get(f);
        return v == null || v.isNull() ? null : v.decimalValue();
    }

    private static String join(JsonNode arr, String sep) {
        if (arr == null || arr.isNull() || arr.isEmpty()) return null;
        List<String> out = new ArrayList<>();
        arr.forEach(x -> out.add(x.asText()));
        return String.join(sep, out);
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
