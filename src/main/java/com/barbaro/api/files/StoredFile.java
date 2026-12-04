package com.barbaro.api.files;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "stored_files")
@Getter
@Setter
public class StoredFile {
    public enum Purpose { PRODUCT_IMAGE, CATEGORY_IMAGE, MATERIAL_IMAGE, OPTION_IMAGE, LOGO, PAYMENT_RECEIPT }
    public enum Visibility { PUBLIC, PRIVATE }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Purpose purpose;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Visibility visibility;
    @Column(nullable = false)
    private String storage;
    @Column(name = "storage_key", nullable = false)
    private String storageKey;
    @Column(name = "public_url")
    private String publicUrl;
    @Column(name = "original_name", nullable = false)
    private String originalName;
    @Column(name = "content_type", nullable = false)
    private String contentType;
    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;
    private Integer width;
    private Integer height;
    @Column(nullable = false)
    private boolean linked;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "content_hash")
    private String contentHash;

    /** URL utilizable por el frontend: pública (Cloudinary) o ruta relativa autenticada de la API. */
    public String displayUrl() {
        if (visibility == Visibility.PUBLIC && publicUrl != null) return publicUrl;
        return "/files/" + id + "/content";
    }
}
