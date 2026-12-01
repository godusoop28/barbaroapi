package com.barbaro.api.files;

/** Abstracción de almacenamiento remoto. Producción: Cloudinary. Desarrollo: disco local. */
public interface FileStorage {

    record StoredObject(String key, String publicUrl, String storage) {}

    StoredObject store(byte[] content, String key, String contentType, StoredFile.Visibility visibility);

    byte[] load(StoredFile file, boolean forPdf);

    void delete(StoredFile file);
}
