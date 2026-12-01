package com.barbaro.api.imports;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.categories.Category;
import com.barbaro.api.categories.CategoryRepository;
import com.barbaro.api.categories.CategoryService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.config.AppProperties;
import com.barbaro.api.customers.Customer;
import com.barbaro.api.customers.CustomerRepository;
import com.barbaro.api.customers.CustomerService;
import com.barbaro.api.materials.*;
import com.barbaro.api.products.Product;
import com.barbaro.api.products.ProductDtos;
import com.barbaro.api.products.ProductRepository;
import com.barbaro.api.products.ProductService;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import com.barbaro.api.suppliers.Supplier;
import com.barbaro.api.suppliers.SupplierRepository;
import com.barbaro.api.suppliers.SupplierService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Importación desde XLSX con Apache POI.
 * Seguridad: sólo .xlsx (sin macros, que nunca se ejecutan), tamaño y filas limitados, no se evalúan
 * fórmulas (se usa el último valor calculado guardado en el archivo), y no se descargan URLs de celdas.
 * Flujo: plantilla → vista previa (nuevos / actualizaciones / errores) → confirmación explícita → resultado.
 */
@Service
public class ImportService {
    private static final long MAX_BYTES = 5L * 1024 * 1024;

    private final ImportJobRepository jobs;
    private final CategoryRepository categories;
    private final CategoryService categoryService;
    private final MaterialRepository materials;
    private final MaterialTypeRepository materialTypes;
    private final MaterialGradeRepository grades;
    private final MaterialService materialService;
    private final ProductRepository products;
    private final ProductService productService;
    private final CustomerRepository customers;
    private final CustomerService customerService;
    private final SupplierRepository suppliers;
    private final SupplierService supplierService;
    private final Validator validator;
    private final ObjectMapper mapper;
    private final AuditService audit;
    private final AppProperties props;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate rowTx;

    public record RowError(String column, String message) {}

    public record PreviewRow(int row, String action, String key, Long existingId, Map<String, String> values, List<RowError> errors) {}

    public record JobDto(Long id, String type, String typeName, String fileName, String status, String updateMode, int totalRows,
                         int newRows, int updateRows, int errorRows, int createdCount, int updatedCount, int skippedCount,
                         Instant createdAt, Instant confirmedAt, List<PreviewRow> rows) {}

    public ImportService(ImportJobRepository jobs, CategoryRepository categories, CategoryService categoryService,
                         MaterialRepository materials, MaterialTypeRepository materialTypes, MaterialGradeRepository grades,
                         MaterialService materialService, ProductRepository products, ProductService productService,
                         CustomerRepository customers, CustomerService customerService, SupplierRepository suppliers,
                         SupplierService supplierService, Validator validator, ObjectMapper mapper, AuditService audit,
                         AppProperties props, JdbcTemplate jdbc, PlatformTransactionManager txm) {
        this.jobs = jobs;
        this.categories = categories;
        this.categoryService = categoryService;
        this.materials = materials;
        this.materialTypes = materialTypes;
        this.grades = grades;
        this.materialService = materialService;
        this.products = products;
        this.productService = productService;
        this.customers = customers;
        this.customerService = customerService;
        this.suppliers = suppliers;
        this.supplierService = supplierService;
        this.validator = validator;
        this.mapper = mapper;
        this.audit = audit;
        this.props = props;
        this.jdbc = jdbc;
        this.rowTx = new TransactionTemplate(txm);
        this.rowTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // =================================================================== plantillas

    public byte[] template(ImportJob.Type type) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(ImportDefinitions.typeName(type));
            CellStyle head = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            head.setFont(bold);
            head.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            List<ImportDefinitions.Column> cols = ImportDefinitions.COLUMNS.get(type);
            Row h = sheet.createRow(0);
            Row ex = sheet.createRow(1);
            for (int i = 0; i < cols.size(); i++) {
                Cell c = h.createCell(i);
                c.setCellValue(cols.get(i).header() + (cols.get(i).required() ? " *" : ""));
                c.setCellStyle(head);
                ex.createCell(i).setCellValue(cols.get(i).example());
                sheet.setColumnWidth(i, 22 * 256);
            }
            sheet.createFreezePane(0, 1);
            Sheet help = wb.createSheet("Instrucciones");
            String[] lines = {
                    "Plantilla de importación: " + ImportDefinitions.typeName(type),
                    "1. Llena una fila por registro a partir de la fila 2 (puedes reemplazar la fila de ejemplo).",
                    "2. Las columnas con * son obligatorias. No cambies los encabezados.",
                    "3. Guarda el archivo como .xlsx (no se aceptan archivos con macros).",
                    "4. Al subirlo verás una vista previa con registros nuevos, actualizaciones y errores antes de confirmar.",
                    "5. Las fórmulas no se interpretan: se toma el valor que muestra la celda.",
                    "Archivos históricos con formatos complejos pueden requerir limpiarse primero (una fila por registro, sin celdas combinadas)."};
            for (int i = 0; i < lines.length; i++) help.createRow(i).createCell(0).setCellValue(lines[i]);
            int r = lines.length + 1;
            for (ImportDefinitions.Column c : cols) {
                Row row = help.createRow(r++);
                row.createCell(0).setCellValue(c.header() + (c.required() ? " (obligatoria)" : ""));
                row.createCell(1).setCellValue(c.help());
            }
            help.setColumnWidth(0, 40 * 256);
            help.setColumnWidth(1, 80 * 256);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // =================================================================== vista previa

    @Transactional
    public JobDto preview(MultipartFile file, ImportJob.Type type, ImportJob.Mode mode) {
        if (file == null || file.isEmpty()) throw ApiException.field("file", "Selecciona un archivo .xlsx.");
        if (file.getSize() > MAX_BYTES) throw ApiException.field("file", "El archivo supera 5 MB.");
        String name = file.getOriginalFilename() == null ? "archivo.xlsx" : file.getOriginalFilename();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) throw ApiException.field("file", "Sólo se aceptan archivos .xlsx (sin macros).");
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("No se pudo leer el archivo.");
        }
        if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K') throw ApiException.field("file", "El archivo no es un Excel .xlsx válido.");

        List<Map<String, String>> raw = read(bytes, type);
        List<PreviewRow> rows = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();
        int rowNumber = 1;
        for (Map<String, String> values : raw) {
            rowNumber++;
            if (values.values().stream().allMatch(String::isBlank)) continue;
            rows.add(analyze(type, rowNumber, values, seenKeys, mode));
        }
        if (rows.isEmpty()) throw ApiException.field("file", "El archivo no contiene registros.");
        ImportJob job = new ImportJob();
        job.setImportType(type);
        job.setFileName(name.length() > 200 ? name.substring(0, 200) : name);
        job.setStatus(ImportJob.Status.PREVIEW);
        job.setUpdateMode(mode);
        job.setTotalRows(rows.size());
        job.setNewRows((int) rows.stream().filter(r -> r.action().equals("NEW")).count());
        job.setUpdateRows((int) rows.stream().filter(r -> r.action().equals("UPDATE")).count());
        job.setErrorRows((int) rows.stream().filter(r -> r.action().equals("ERROR")).count());
        job.setPayload(json(rows));
        job.setCreatedBy(CurrentUser.id());
        job.setCreatedAt(Instant.now());
        jobs.save(job);
        saveErrors(job.getId(), rows);
        return toDto(job, rows);
    }

    private List<Map<String, String>> read(byte[] bytes, ImportJob.Type type) {
        List<ImportDefinitions.Column> cols = ImportDefinitions.COLUMNS.get(type);
        List<Map<String, String>> out = new ArrayList<>();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = wb.getSheetAt(0);
            Row header = sheet.getRow(sheet.getFirstRowNum());
            if (header == null) throw ApiException.field("file", "La primera fila debe contener los encabezados de la plantilla.");
            DataFormatter fmt = new DataFormatter(new Locale("es", "MX"));
            Map<String, Integer> index = new HashMap<>();
            for (Cell c : header) {
                String h = normalizeHeader(fmt.formatCellValue(c));
                if (!h.isEmpty()) index.put(h, c.getColumnIndex());
            }
            List<String> missing = cols.stream().filter(c -> c.required() && !index.containsKey(normalizeHeader(c.header())))
                    .map(ImportDefinitions.Column::header).toList();
            if (!missing.isEmpty()) {
                throw ApiException.field("file", "Faltan columnas obligatorias: " + String.join(", ", missing)
                        + ". Descarga la plantilla de " + ImportDefinitions.typeName(type).toLowerCase(Locale.ROOT) + ".");
            }
            int last = sheet.getLastRowNum();
            if (last > props.imports().maxRows()) throw ApiException.field("file", "El archivo tiene más de " + props.imports().maxRows() + " filas.");
            for (int r = sheet.getFirstRowNum() + 1; r <= last; r++) {
                Row row = sheet.getRow(r);
                Map<String, String> values = new LinkedHashMap<>();
                for (ImportDefinitions.Column c : cols) {
                    Integer i = index.get(normalizeHeader(c.header()));
                    values.put(c.header(), i == null || row == null ? "" : cellText(row.getCell(i), fmt));
                }
                out.add(values);
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw ApiException.field("file", "No se pudo leer el archivo de Excel. Verifica que no esté protegido o dañado.");
        }
        return out;
    }

    /** Lee el valor visible de la celda. Las fórmulas NO se evalúan: se usa el resultado guardado. */
    private static String cellText(Cell cell, DataFormatter fmt) {
        if (cell == null) return "";
        if (cell.getCellType() == CellType.FORMULA) {
            return switch (cell.getCachedFormulaResultType()) {
                case NUMERIC -> BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
                case STRING -> cell.getStringCellValue().trim();
                case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
                default -> "";
            };
        }
        if (cell.getCellType() == CellType.NUMERIC && !DateUtil.isCellDateFormatted(cell)) {
            return BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
        }
        String v = fmt.formatCellValue(cell).trim();
        return v.length() > 2000 ? v.substring(0, 2000) : v;
    }

    private static String normalizeHeader(String h) {
        return Codes.normalize(h.replace("*", "")) == null ? "" : Codes.normalize(h.replace("*", ""));
    }

    // =================================================================== análisis por tipo

    private PreviewRow analyze(ImportJob.Type type, int row, Map<String, String> v, Set<String> seen, ImportJob.Mode mode) {
        List<RowError> errors = new ArrayList<>();
        for (ImportDefinitions.Column c : ImportDefinitions.COLUMNS.get(type)) {
            if (c.required() && v.getOrDefault(c.header(), "").isBlank()) errors.add(new RowError(c.header(), "Es obligatorio."));
        }
        String key = null;
        Long existing = null;
        try {
            switch (type) {
                case CATEGORIES -> {
                    key = Codes.segment(v.get("Prefijo"));
                    existing = key == null ? null : categories.findByCode(key).map(Category::getId).orElse(null);
                    validate(categoryRequest(v, null), errors);
                    integer(v, "Orden", errors);
                }
                case MATERIALS -> {
                    key = Codes.normalize(v.get("Código"));
                    existing = key == null ? null : materials.findByCode(key).map(Material::getId).orElse(null);
                    MaterialType t = findType(v.get("Tipo de material"));
                    if (t == null && !v.get("Tipo de material").isBlank()) errors.add(new RowError("Tipo de material", "No existe ese tipo de material."));
                    if (t != null && !v.get("Rango comercial").isBlank() && findGrade(t.getId(), v.get("Rango comercial")) == null) {
                        errors.add(new RowError("Rango comercial", "No existe ese rango para el tipo indicado."));
                    }
                    Integer unit = jdbc.queryForObject("select count(*) from measurement_units where code = ?", Integer.class, v.get("Unidad").trim().toUpperCase(Locale.ROOT));
                    if (!v.get("Unidad").isBlank() && (unit == null || unit == 0)) errors.add(new RowError("Unidad", "Unidad no registrada."));
                    decimal(v, "Precio por unidad", errors);
                    if (!v.get("Precio por unidad").isBlank() && !CurrentUser.has(Perms.PRICING_MANAGE)) {
                        errors.add(new RowError("Precio por unidad", "No tienes permiso para importar precios."));
                    }
                    if (!v.get("Proveedor").isBlank() && suppliers.findFirstByName(v.get("Proveedor").trim()).isEmpty()) {
                        errors.add(new RowError("Proveedor", "No existe ese proveedor."));
                    }
                    if (t != null) validate(materialRequest(v, null), errors);
                }
                case PRODUCTS -> {
                    key = Codes.normalize(v.get("Código base"));
                    existing = key == null ? null : products.findByBaseCode(key).map(Product::getId).orElse(null);
                    if (findCategory(v.get("Categoría")) == null && !v.get("Categoría").isBlank()) errors.add(new RowError("Categoría", "No existe esa categoría."));
                    for (String col : List.of("Largo", "Ancho", "Alto", "Profundidad", "Diámetro", "Costo base", "Precio fijo")) decimal(v, col, errors);
                    integer(v, "Días de fabricación", errors);
                    String m = v.get("Modo de precio").trim().toUpperCase(Locale.ROOT);
                    if (!m.isEmpty() && !m.equals("COSTO") && !m.equals("FIJO")) errors.add(new RowError("Modo de precio", "Usa COSTO o FIJO."));
                    if ((!v.get("Costo base").isBlank() || !v.get("Precio fijo").isBlank()) && !CurrentUser.has(Perms.PRICING_MANAGE)) {
                        errors.add(new RowError("Costo base", "No tienes permiso para importar costos o precios."));
                    }
                    if (errors.isEmpty()) validate(productRequest(v, null), errors);
                }
                case CUSTOMERS -> {
                    String email = v.get("Correo").trim().toLowerCase(Locale.ROOT);
                    String phone = v.get("Teléfono").replaceAll("[^0-9]", "");
                    key = !email.isEmpty() ? email : (!phone.isEmpty() ? phone : (v.get("Nombre") + " " + v.get("Apellidos")).trim().toLowerCase(Locale.ROOT));
                    var dups = customerService.duplicates(null, v.get("Nombre"), v.get("Apellidos"), v.get("Teléfono"), v.get("Correo"));
                    existing = dups.isEmpty() ? null : dups.get(0).id();
                    validate(customerRequest(v, null), errors);
                }
                case SUPPLIERS -> {
                    key = v.get("Nombre comercial").trim().toLowerCase(Locale.ROOT);
                    existing = suppliers.findFirstByName(v.get("Nombre comercial").trim()).map(Supplier::getId).orElse(null);
                    integer(v, "Días de entrega", errors);
                    if (errors.isEmpty()) validate(supplierRequest(v, null), errors);
                }
            }
        } catch (ApiException e) {
            errors.add(new RowError(null, e.getMessage()));
        }
        if (key != null && !key.isBlank() && !seen.add(key)) errors.add(new RowError(null, "Registro duplicado dentro del archivo (" + key + ")."));
        String action;
        if (!errors.isEmpty()) action = "ERROR";
        else if (existing != null) action = mode == ImportJob.Mode.CREATE_AND_UPDATE ? "UPDATE" : "SKIP";
        else action = "NEW";
        return new PreviewRow(row, action, key, existing, v, errors);
    }

    // =================================================================== confirmación

    public JobDto confirm(Long jobId) {
        ImportJob job = rowTx.execute(s -> {
            ImportJob j = jobs.findForUpdate(jobId).orElseThrow(() -> ApiException.notFound("La importación"));
            if (j.getStatus() != ImportJob.Status.PREVIEW) throw ApiException.conflict("Esta importación ya fue procesada.");
            if (!Objects.equals(j.getCreatedBy(), CurrentUser.id())) throw ApiException.forbidden("Sólo quien cargó el archivo puede confirmarlo.");
            if (j.getCreatedAt().isBefore(Instant.now().minus(Duration.ofHours(24)))) {
                j.setStatus(ImportJob.Status.EXPIRED);
                jobs.save(j);
                throw ApiException.business("La vista previa expiró. Vuelve a cargar el archivo.");
            }
            j.setStatus(ImportJob.Status.COMPLETED); // reserva: evita doble confirmación concurrente
            j.setConfirmedAt(Instant.now());
            return jobs.save(j);
        });
        List<PreviewRow> rows = parse(job.getPayload());
        List<PreviewRow> result = new ArrayList<>();
        int created = 0, updated = 0, skipped = 0;
        for (PreviewRow r : rows) {
            if (r.action().equals("ERROR") || r.action().equals("SKIP")) {
                skipped++;
                result.add(r);
                continue;
            }
            try {
                rowTx.executeWithoutResult(s -> apply(job.getImportType(), r));
                if (r.action().equals("NEW")) created++; else updated++;
                result.add(r);
            } catch (ApiException e) {
                skipped++;
                result.add(new PreviewRow(r.row(), "ERROR", r.key(), r.existingId(), r.values(), List.of(new RowError(null, e.getMessage()))));
            } catch (Exception e) {
                skipped++;
                result.add(new PreviewRow(r.row(), "ERROR", r.key(), r.existingId(), r.values(),
                        List.of(new RowError(null, "No se pudo guardar el registro (posible duplicado o dato inválido)."))));
            }
        }
        final int c = created, u = updated, sk = skipped;
        return rowTx.execute(s -> {
            ImportJob j = jobs.findById(jobId).orElseThrow();
            j.setCreatedCount(c);
            j.setUpdatedCount(u);
            j.setSkippedCount(sk);
            j.setErrorRows((int) result.stream().filter(x -> x.action().equals("ERROR")).count());
            j.setPayload(json(result));
            jobs.save(j);
            jdbc.update("delete from import_errors where job_id = ?", jobId);
            saveErrors(jobId, result);
            audit.record("IMPORT_COMPLETED", "IMPORT", jobId, "Importó " + ImportDefinitions.typeName(j.getImportType()).toLowerCase(Locale.ROOT)
                    + ": " + c + " nuevos, " + u + " actualizados, " + sk + " omitidos");
            return toDto(j, result);
        });
    }

    private void apply(ImportJob.Type type, PreviewRow r) {
        Map<String, String> v = r.values();
        boolean update = r.action().equals("UPDATE");
        switch (type) {
            case CATEGORIES -> {
                if (update) categoryService.update(r.existingId(), categoryRequest(v, null));
                else categoryService.create(categoryRequest(v, null));
            }
            case MATERIALS -> {
                if (update) materialService.update(r.existingId(), materialRequest(v, null));
                else materialService.create(materialRequest(v, null));
            }
            case PRODUCTS -> {
                if (update) productService.update(r.existingId(), productRequest(v, null));
                else productService.create(productRequest(v, null));
                if (v.get("Activo").trim().equalsIgnoreCase("no")) {
                    Long id = products.findByBaseCode(Codes.normalize(v.get("Código base"))).map(Product::getId).orElseThrow();
                    productService.setStatus(id, false);
                }
            }
            case CUSTOMERS -> {
                if (update) customerService.update(r.existingId(), customerRequest(v, null));
                else customerService.create(customerRequest(v, null));
            }
            case SUPPLIERS -> {
                if (update) supplierService.update(r.existingId(), supplierRequest(v, null));
                else supplierService.create(supplierRequest(v, null));
            }
        }
    }

    // =================================================================== consultas

    @Transactional(readOnly = true)
    public JobDto get(Long id) {
        ImportJob j = jobs.findById(id).orElseThrow(() -> ApiException.notFound("La importación"));
        return toDto(j, parse(j.getPayload()));
    }

    @Transactional(readOnly = true)
    public PageResponse<JobDto> list(Integer page, Integer size) {
        var result = jobs.findAllByOrderByCreatedAtDesc(PageRequest.of(page == null ? 0 : page, size == null ? 20 : Math.min(size, 50)));
        return PageResponse.of(result, j -> toDto(j, null));
    }

    @Transactional(readOnly = true)
    public List<RowError> errors(Long id) {
        jobs.findById(id).orElseThrow(() -> ApiException.notFound("La importación"));
        return jdbc.query("select row_number, column_name, message from import_errors where job_id = ? order by row_number, id",
                (rs, i) -> new RowError((rs.getString(2) == null ? "" : rs.getString(2)) + " (fila " + rs.getInt(1) + ")", rs.getString(3)), id);
    }

    /** Reporte de errores descargable en Excel. */
    @Transactional(readOnly = true)
    public byte[] errorReport(Long id) {
        ImportJob j = jobs.findById(id).orElseThrow(() -> ApiException.notFound("La importación"));
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet s = wb.createSheet("Errores");
            Row h = s.createRow(0);
            h.createCell(0).setCellValue("Fila");
            h.createCell(1).setCellValue("Columna");
            h.createCell(2).setCellValue("Problema");
            int[] r = {1};
            jdbc.query("select row_number, column_name, message from import_errors where job_id = ? order by row_number, id", rs -> {
                Row row = s.createRow(r[0]++);
                row.createCell(0).setCellValue(rs.getInt(1));
                row.createCell(1).setCellValue(rs.getString(2) == null ? "" : rs.getString(2));
                row.createCell(2).setCellValue(rs.getString(3));
            }, j.getId());
            s.setColumnWidth(1, 25 * 256);
            s.setColumnWidth(2, 90 * 256);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // =================================================================== construcción de solicitudes

    private CategoryService.CategoryRequest categoryRequest(Map<String, String> v, Long version) {
        return new CategoryService.CategoryRequest(v.get("Nombre").trim(), v.get("Prefijo").trim(), blank(v.get("Descripción")),
                null, parseInt(v.get("Orden")), version);
    }

    private MaterialService.MaterialRequest materialRequest(Map<String, String> v, Long version) {
        MaterialType t = findType(v.get("Tipo de material"));
        MaterialGrade g = t == null || v.get("Rango comercial").isBlank() ? null : findGrade(t.getId(), v.get("Rango comercial"));
        Long supplierId = v.get("Proveedor").isBlank() ? null : suppliers.findFirstByName(v.get("Proveedor").trim()).map(Supplier::getId).orElse(null);
        BigDecimal price = parseDecimal(v.get("Precio por unidad"));
        if (price == null && !v.get("Código").isBlank()) {
            price = materials.findByCode(Codes.normalize(v.get("Código"))).map(Material::getUnitPrice).orElse(null);
        }
        return new MaterialService.MaterialRequest(v.get("Código").trim(), v.get("Nombre").trim(), t == null ? null : t.getId(),
                g == null ? null : g.getId(), blank(v.get("Descripción")), null, blank(v.get("Color")),
                v.get("Unidad").trim().toUpperCase(Locale.ROOT), price, supplierId, blank(v.get("Observaciones")), version);
    }

    private ProductDtos.ProductRequest productRequest(Map<String, String> v, Long version) {
        Category c = findCategory(v.get("Categoría"));
        String mode = v.get("Modo de precio").trim().equalsIgnoreCase("FIJO") ? "FIXED_PRICE" : "COST_PLUS";
        boolean canPrice = CurrentUser.has(Perms.PRICING_MANAGE);
        Product existing = products.findByBaseCode(Codes.normalize(v.get("Código base"))).orElse(null);
        BigDecimal cost = parseDecimal(v.get("Costo base"));
        BigDecimal fixed = parseDecimal(v.get("Precio fijo"));
        if (existing != null) {
            if (cost == null) cost = existing.getBaseCost();
            if (fixed == null) fixed = existing.getFixedPrice();
        }
        String unit = v.get("Unidad de medida").isBlank() ? "cm" : v.get("Unidad de medida").trim().toLowerCase(Locale.ROOT);
        return new ProductDtos.ProductRequest(v.get("Nombre").trim(), v.get("Código base").trim(), c == null ? null : c.getId(),
                blank(v.get("Descripción")), blank(v.get("Descripción comercial")), parseInt(v.get("Días de fabricación")), null, unit,
                parseDecimal(v.get("Largo")), parseDecimal(v.get("Ancho")), parseDecimal(v.get("Alto")), parseDecimal(v.get("Profundidad")),
                parseDecimal(v.get("Diámetro")), null, canPrice ? mode : (existing == null ? null : existing.getPricingMode().name()),
                canPrice ? cost : null, canPrice ? fixed : null,
                existing == null || !canPrice ? null : existing.getMarkupStrategy(), existing == null || !canPrice ? null : existing.getMarkupPercent(),
                existing == null || !canPrice ? null : existing.getPackagingCost(), existing == null ? null : existing.getPackagingMode().name(),
                existing == null || !canPrice ? null : existing.getFreightCost(), existing == null ? null : existing.getFreightMode().name(),
                existing == null || !canPrice ? null : existing.getSpecialCost(), existing == null ? null : existing.getSpecialCostNotes(), version);
    }

    private CustomerService.CustomerRequest customerRequest(Map<String, String> v, Long version) {
        return new CustomerService.CustomerRequest(v.get("Nombre").trim(), blank(v.get("Apellidos")), blank(v.get("Nombre comercial")),
                blank(v.get("Razón social")), blank(v.get("Teléfono")), blank(v.get("WhatsApp")), blank(v.get("Correo")),
                blank(v.get("Dirección")), blank(v.get("Ciudad")), blank(v.get("Estado")), blank(v.get("Código postal")),
                blank(v.get("RFC")), null, null, blank(v.get("Observaciones")), version);
    }

    private SupplierService.SupplierRequest supplierRequest(Map<String, String> v, Long version) {
        return new SupplierService.SupplierRequest(v.get("Nombre comercial").trim(), blank(v.get("Razón social")), blank(v.get("Contacto")),
                blank(v.get("Teléfono")), blank(v.get("Correo")), blank(v.get("Dirección")), blank(v.get("Especialidades")),
                blank(v.get("Condiciones de pago")), parseInt(v.get("Días de entrega")), blank(v.get("Observaciones")), version);
    }

    // =================================================================== utilidades

    private MaterialType findType(String raw) {
        if (raw == null || raw.isBlank()) return null;
        return materialTypes.findByNameIgnoreCase(raw.trim()).or(() -> materialTypes.findByCode(Codes.segment(raw))).orElse(null);
    }

    private MaterialGrade findGrade(Long typeId, String raw) {
        return grades.findByMaterialTypeIdOrderBySortOrderAscNameAsc(typeId).stream()
                .filter(g -> g.getName().equalsIgnoreCase(raw.trim()) || g.getCode().equals(Codes.segment(raw))).findFirst().orElse(null);
    }

    private Category findCategory(String raw) {
        if (raw == null || raw.isBlank()) return null;
        return categories.findByCode(Codes.segment(raw)).or(() -> categories.findByNameIgnoreCase(raw.trim())).orElse(null);
    }

    private <T> void validate(T req, List<RowError> errors) {
        for (ConstraintViolation<T> v : validator.validate(req)) errors.add(new RowError(v.getPropertyPath().toString(), v.getMessage()));
    }

    private static void decimal(Map<String, String> v, String col, List<RowError> errors) {
        String s = v.getOrDefault(col, "");
        if (s.isBlank()) return;
        BigDecimal d = parseDecimal(s);
        if (d == null) errors.add(new RowError(col, "Debe ser un número."));
        else if (d.signum() < 0) errors.add(new RowError(col, "No puede ser negativo."));
    }

    private static void integer(Map<String, String> v, String col, List<RowError> errors) {
        String s = v.getOrDefault(col, "");
        if (!s.isBlank() && parseInt(s) == null) errors.add(new RowError(col, "Debe ser un número entero."));
    }

    static BigDecimal parseDecimal(String s) {
        if (s == null || s.isBlank()) return null;
        String clean = s.trim().replace("$", "").replace(",", "").replace(" ", "");
        try {
            return new BigDecimal(clean);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static Integer parseInt(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return new BigDecimal(s.trim()).intValueExact();
        } catch (Exception e) {
            return null;
        }
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private void saveErrors(Long jobId, List<PreviewRow> rows) {
        for (PreviewRow r : rows) {
            for (RowError e : r.errors()) {
                String col = e.column() == null ? null : (e.column().length() > 80 ? e.column().substring(0, 80) : e.column());
                String msg = e.message().length() > 500 ? e.message().substring(0, 500) : e.message();
                jdbc.update("insert into import_errors (job_id, row_number, column_name, message) values (?, ?, ?, ?)", jobId, r.row(), col, msg);
            }
        }
    }

    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private List<PreviewRow> parse(String payload) {
        if (payload == null) return List.of();
        try {
            return mapper.readValue(payload, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private static JobDto toDto(ImportJob j, List<PreviewRow> rows) {
        return new JobDto(j.getId(), j.getImportType().name(), ImportDefinitions.typeName(j.getImportType()), j.getFileName(),
                j.getStatus().name(), j.getUpdateMode().name(), j.getTotalRows(), j.getNewRows(), j.getUpdateRows(), j.getErrorRows(),
                j.getCreatedCount(), j.getUpdatedCount(), j.getSkippedCount(), j.getCreatedAt(), j.getConfirmedAt(), rows);
    }
}
