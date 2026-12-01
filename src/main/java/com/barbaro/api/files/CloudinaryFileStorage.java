package com.barbaro.api.files;

import com.barbaro.api.config.AppProperties;
import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Cloudinary:
 * <ul>
 *   <li>Imágenes del catálogo: tipo "upload" (URL pública optimizable).</li>
 *   <li>Comprobantes financieros: tipo "authenticated" (sin URL pública). La API los descarga con
 *       una URL firmada que nunca sale del servidor y los entrega sólo a usuarios autorizados.</li>
 * </ul>
 * Los secretos permanecen únicamente en el backend.
 */
public class CloudinaryFileStorage implements FileStorage {
    private final Cloudinary cloudinary;
    private final String folder;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    public CloudinaryFileStorage(AppProperties props) {
        var c = props.cloudinary();
        this.cloudinary = new Cloudinary(ObjectUtils.asMap(
                "cloud_name", c.cloudName(), "api_key", c.apiKey(), "api_secret", c.apiSecret(), "secure", true));
        this.folder = c.folder() == null || c.folder().isBlank() ? "barbaro" : c.folder();
    }

    @Override
    public StoredObject store(byte[] content, String key, String contentType, StoredFile.Visibility visibility) {
        boolean image = contentType.startsWith("image/");
        String publicId = folder + "/" + stripExtension(key);
        try {
            Map<?, ?> result = cloudinary.uploader().upload(content, ObjectUtils.asMap(
                    "public_id", publicId,
                    "resource_type", image ? "image" : "raw",
                    "type", visibility == StoredFile.Visibility.PUBLIC ? "upload" : "authenticated",
                    "overwrite", false));
            String url = visibility == StoredFile.Visibility.PUBLIC ? (String) result.get("secure_url") : null;
            String storedId = (String) result.get("public_id");
            return new StoredObject(storedId + (image ? "" : extension(key)), url, "cloudinary");
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo subir el archivo", e);
        }
    }

    @Override
    public byte[] load(StoredFile file, boolean forPdf) {
        boolean image = file.getContentType().startsWith("image/");
        String url;
        if (file.getVisibility() == StoredFile.Visibility.PUBLIC && file.getPublicUrl() != null) {
            url = forPdf && image ? file.getPublicUrl().replace("/upload/", "/upload/f_jpg,q_85,w_700,c_limit/") : file.getPublicUrl();
        } else {
            var builder = cloudinary.url().type("authenticated").signed(true).secure(true).resourceType(image ? "image" : "raw");
            url = builder.generate(file.getStorageKey());
        }
        try {
            HttpResponse<InputStream> res = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() != 200) throw new IOException("Cloudinary respondió " + res.statusCode());
            try (InputStream in = res.body()) {
                return in.readNBytes(25 * 1024 * 1024);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo obtener el archivo", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void delete(StoredFile file) {
        boolean image = file.getContentType().startsWith("image/");
        try {
            cloudinary.uploader().destroy(file.getStorageKey(), ObjectUtils.asMap(
                    "resource_type", image ? "image" : "raw",
                    "type", file.getVisibility() == StoredFile.Visibility.PUBLIC ? "upload" : "authenticated",
                    "invalidate", true));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String stripExtension(String key) {
        int i = key.lastIndexOf('.');
        return i > 0 ? key.substring(0, i) : key;
    }

    private static String extension(String key) {
        int i = key.lastIndexOf('.');
        return i > 0 ? key.substring(i) : "";
    }
}
