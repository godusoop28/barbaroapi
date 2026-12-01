package com.barbaro.api.files;

import com.barbaro.api.config.AppProperties;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Almacenamiento en disco SÓLO para desarrollo local. Render no ofrece disco persistente en
 * el plan web estándar: en producción se exige Cloudinary (ver StorageConfig).
 */
public class LocalFileStorage implements FileStorage {
    private final Path root;

    public LocalFileStorage(AppProperties props) {
        this.root = Path.of(props.storage().localPath()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public StoredObject store(byte[] content, String key, String contentType, StoredFile.Visibility visibility) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new StoredObject(key, null, "local");
    }

    @Override
    public byte[] load(StoredFile file, boolean forPdf) {
        try {
            return Files.readAllBytes(resolve(file.getStorageKey()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void delete(StoredFile file) {
        try {
            Files.deleteIfExists(resolve(file.getStorageKey()));
        } catch (IOException ignored) {
            // archivo ya inexistente
        }
    }

    private Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) throw new IllegalArgumentException("Ruta de archivo inválida");
        return p;
    }
}
