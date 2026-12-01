package com.barbaro.api.files;

import com.barbaro.api.common.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Almacenamiento no configurado (producción sin credenciales de Cloudinary).
 * La API funciona con normalidad; sólo subir o leer archivos responde con un mensaje claro.
 */
public class UnconfiguredStorage implements FileStorage {
    private static ApiException error() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STORAGE_NOT_CONFIGURED",
                "El almacenamiento de archivos aún no está configurado. Un administrador debe capturar las credenciales de Cloudinary en el servidor.");
    }

    @Override
    public StoredObject store(byte[] content, String key, String contentType, StoredFile.Visibility visibility) {
        throw error();
    }

    @Override
    public byte[] load(StoredFile file, boolean forPdf) {
        throw error();
    }

    @Override
    public void delete(StoredFile file) {
        // nada que eliminar
    }
}
