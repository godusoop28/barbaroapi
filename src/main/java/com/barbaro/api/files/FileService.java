package com.barbaro.api.files;

import com.barbaro.api.common.ApiException;
import com.barbaro.api.config.AppProperties;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Validación y registro de archivos:
 * tamaño máximo por tipo, extensión permitida, verificación de la firma real del contenido
 * (no se confía en el Content-Type del navegador), nombres seguros y gestión de huérfanos.
 */
@Service
public class FileService {
    private static final Logger log = LoggerFactory.getLogger(FileService.class);
    private static final Set<String> IMAGE_EXT = Set.of("jpg", "jpeg", "png", "webp");
    private static final Set<String> RECEIPT_EXT = Set.of("jpg", "jpeg", "png", "webp", "pdf");

    private final StoredFileRepository repo;
    private final FileStorage storage;
    private final AppProperties props;

    /** thumbUrl: miniatura optimizada (Cloudinary: recorte 480×360, calidad y formato automáticos); igual a url en otros almacenes. */
    public record FileDto(Long id, String url, String originalName, String contentType, long sizeBytes,
                          Integer width, Integer height, String purpose, String thumbUrl) {}

    public FileService(StoredFileRepository repo, FileStorage storage, AppProperties props) {
        this.repo = repo;
        this.storage = storage;
        this.props = props;
    }

    @Transactional
    public FileDto upload(MultipartFile file, StoredFile.Purpose purpose) {
        requireUploadPermission(purpose);
        if (file == null || file.isEmpty()) throw ApiException.field("file", "Selecciona un archivo.");
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("No se pudo leer el archivo.");
        }
        return store(bytes, file.getOriginalFilename(), purpose);
    }

    @Transactional
    public FileDto store(byte[] bytes, String originalName, StoredFile.Purpose purpose) {
        boolean receipt = purpose == StoredFile.Purpose.PAYMENT_RECEIPT;
        long max = receipt ? props.storage().maxDocumentBytes() : props.storage().maxImageBytes();
        if (bytes.length == 0) throw ApiException.field("file", "El archivo está vacío.");
        if (bytes.length > max) throw ApiException.field("file", "El archivo supera el tamaño máximo de " + (max / (1024 * 1024)) + " MB.");

        String safeName = safeName(originalName);
        String ext = extension(safeName);
        String hash = sha256(bytes);
        // Fotografías de producto: el mismo archivo subido otra vez reutiliza el registro existente (sin duplicar en Cloudinary).
        if (purpose == StoredFile.Purpose.PRODUCT_IMAGE) {
            var same = repo.findFirstByContentHashAndPurposeOrderByIdAsc(hash, purpose);
            if (same.isPresent()) return toDto(same.get());
        }
        if (!(receipt ? RECEIPT_EXT : IMAGE_EXT).contains(ext)) {
            throw ApiException.field("file", receipt ? "Formato no permitido. Usa JPG, PNG, WEBP o PDF." : "Formato no permitido. Usa JPG, PNG o WEBP.");
        }
        String detected = detectContentType(bytes);
        if (detected == null || (!receipt && detected.equals("application/pdf"))) {
            throw ApiException.field("file", "El contenido del archivo no corresponde a un formato permitido.");
        }
        Integer w = null, h = null;
        if (detected.equals("image/jpeg") || detected.equals("image/png")) {
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                if (img == null) throw ApiException.field("file", "La imagen está dañada o no es válida.");
                w = img.getWidth();
                h = img.getHeight();
            } catch (IOException e) {
                throw ApiException.field("file", "La imagen está dañada o no es válida.");
            }
        }
        StoredFile.Visibility visibility = receipt ? StoredFile.Visibility.PRIVATE : StoredFile.Visibility.PUBLIC;
        LocalDate d = LocalDate.now();
        String key = purpose.name().toLowerCase(Locale.ROOT) + "/" + d.getYear() + "/" + String.format("%02d", d.getMonthValue())
                + "/" + UUID.randomUUID() + "." + (ext.equals("jpeg") ? "jpg" : ext);
        StoredFile saved = persist(bytes, key, safeName, detected, w, h, purpose, visibility);
        saved.setContentHash(hash);
        return toDto(repo.save(saved));
    }

    static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Imagen con clave determinista (carga interna del catálogo, ej. "products/sof-001.jpg" →
     * Cloudinary "barbaro/products/sof-001"). Si ya existe un registro con esa clave se reutiliza,
     * por lo que volver a ejecutar la carga no duplica archivos.
     */
    @Transactional
    public FileDto storeCatalogImage(byte[] bytes, String key, StoredFile.Purpose purpose) {
        String keyNoExt = key.contains(".") ? key.substring(0, key.lastIndexOf('.')) : key;
        var existing = repo.findFirstByStorageKeyOrStorageKeyEndingWith(key, "/" + keyNoExt);
        if (existing.isPresent()) return toDto(existing.get());
        if (bytes.length == 0 || bytes.length > props.storage().maxImageBytes()) throw ApiException.field("file", "Tamaño de imagen no válido: " + key);
        String detected = detectContentType(bytes);
        if (detected == null || !detected.startsWith("image/")) throw ApiException.field("file", "El archivo no es una imagen válida: " + key);
        Integer w = null, h = null;
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
            if (img != null) { w = img.getWidth(); h = img.getHeight(); }
        } catch (IOException e) {
            throw ApiException.field("file", "La imagen está dañada: " + key);
        }
        String name = key.substring(key.lastIndexOf('/') + 1);
        return toDto(persist(bytes, key, name, detected, w, h, purpose, StoredFile.Visibility.PUBLIC));
    }

    private StoredFile persist(byte[] bytes, String key, String safeName, String detected, Integer w, Integer h,
                               StoredFile.Purpose purpose, StoredFile.Visibility visibility) {
        FileStorage.StoredObject obj = storage.store(bytes, key, detected, visibility);

        StoredFile f = new StoredFile();
        f.setPurpose(purpose);
        f.setVisibility(visibility);
        f.setStorage(obj.storage());
        f.setStorageKey(obj.key());
        f.setPublicUrl(obj.publicUrl());
        f.setOriginalName(safeName);
        f.setContentType(detected);
        f.setSizeBytes(bytes.length);
        f.setWidth(w);
        f.setHeight(h);
        f.setLinked(false);
        f.setCreatedBy(CurrentUser.id());
        f.setCreatedAt(Instant.now());
        return repo.save(f);
    }

    /** Marca un archivo como usado por una entidad; valida que su propósito sea el esperado. */
    @Transactional
    public StoredFile link(Long fileId, StoredFile.Purpose expected) {
        if (fileId == null) return null;
        StoredFile f = repo.findById(fileId).orElseThrow(() -> ApiException.notFound("El archivo"));
        if (f.getPurpose() != expected) throw ApiException.field("fileId", "El archivo no corresponde al tipo esperado.");
        if (!f.isLinked()) {
            f.setLinked(true);
            repo.save(f);
        }
        return f;
    }

    /** Libera un archivo que ya no se usa (se elimina en la limpieza si nada histórico lo referencia). */
    @Transactional
    public void unlink(Long fileId) {
        if (fileId == null) return;
        repo.findById(fileId).ifPresent(f -> {
            if (repo.usedByQuotation(f.getId())) return; // conservar referencia histórica estable
            f.setLinked(false);
            repo.save(f);
        });
    }

    @Transactional(readOnly = true)
    public StoredFile getAuthorized(Long id) {
        StoredFile f = repo.findById(id).orElseThrow(() -> ApiException.notFound("El archivo"));
        if (f.getPurpose() == StoredFile.Purpose.PAYMENT_RECEIPT) {
            boolean customer = repo.usedByCustomerPayment(id);
            boolean supplier = repo.usedBySupplierPayment(id);
            boolean allowed = (customer && CurrentUser.has(Perms.CUSTOMER_PAYMENTS_VIEW))
                    || (supplier && CurrentUser.has(Perms.SUPPLIER_PAYMENTS_VIEW))
                    || (!customer && !supplier && f.getCreatedBy() != null && f.getCreatedBy().equals(CurrentUser.id()));
            if (!allowed) throw ApiException.forbidden("No tienes permiso para consultar este comprobante.");
        }
        return f;
    }

    public byte[] content(StoredFile f) {
        return storage.load(f, false);
    }

    /** Bytes para incrustar en PDF (sin verificación de permisos: lo usa el generador ya autorizado). */
    public byte[] contentForPdf(Long id) {
        try {
            return repo.findById(id).map(f -> storage.load(f, true)).orElse(null);
        } catch (Exception e) {
            log.warn("No se pudo cargar la imagen {} para PDF: {}", id, e.getMessage());
            return null;
        }
    }

    @Transactional(readOnly = true)
    public FileDto dto(Long id) {
        return repo.findById(id).map(FileService::toDto).orElse(null);
    }

    /** Limpieza diaria de archivos subidos que nunca se asociaron (o que se liberaron). */
    @Scheduled(cron = "0 0 4 * * *")
    @Transactional
    public void cleanupOrphans() {
        for (StoredFile f : repo.findOrphans(Instant.now().minus(Duration.ofHours(24)))) {
            try {
                storage.delete(f);
                repo.delete(f);
            } catch (Exception e) {
                log.warn("No se pudo eliminar el archivo huérfano {}: {}", f.getId(), e.getMessage());
            }
        }
    }

    public static FileDto toDto(StoredFile f) {
        String url = f.displayUrl();
        return new FileDto(f.getId(), url, f.getOriginalName(), f.getContentType(), f.getSizeBytes(),
                f.getWidth(), f.getHeight(), f.getPurpose().name(), thumb(url, f.getContentType()));
    }

    /** Miniatura por transformación de Cloudinary (no se guarda otro archivo). */
    static String thumb(String url, String contentType) {
        if (url == null || contentType == null || !contentType.startsWith("image/")) return url;
        int i = url.indexOf("/image/upload/");
        if (!url.contains("res.cloudinary.com") || i < 0) return url;
        int at = i + "/image/upload/".length();
        return url.substring(0, at) + "c_fill,w_480,h_360,q_auto,f_auto/" + url.substring(at);
    }

    private void requireUploadPermission(StoredFile.Purpose purpose) {
        boolean ok = switch (purpose) {
            case PRODUCT_IMAGE -> CurrentUser.has(Perms.PRODUCTS_CREATE) || CurrentUser.has(Perms.PRODUCTS_UPDATE);
            case CATEGORY_IMAGE -> CurrentUser.has(Perms.CATEGORIES_MANAGE);
            case MATERIAL_IMAGE -> CurrentUser.has(Perms.MATERIALS_MANAGE);
            case OPTION_IMAGE -> false; // módulo de características retirado
            case LOGO -> CurrentUser.has(Perms.SETTINGS_MANAGE);
            case PAYMENT_RECEIPT -> CurrentUser.has(Perms.CUSTOMER_PAYMENTS_REGISTER) || CurrentUser.has(Perms.SUPPLIER_PAYMENTS_REGISTER);
        };
        if (!ok) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "No tienes permiso para subir este tipo de archivo.");
    }

    static String detectContentType(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        if (b.length >= 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') return "application/pdf";
        return null;
    }

    static String safeName(String original) {
        String n = original == null ? "archivo" : original.replace("\\", "/");
        n = n.substring(n.lastIndexOf('/') + 1);
        n = n.replaceAll("[^A-Za-z0-9._ -]", "_").trim();
        if (n.isEmpty() || n.startsWith(".")) n = "archivo" + n;
        return n.length() > 120 ? n.substring(n.length() - 120) : n;
    }

    static String extension(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }
}
