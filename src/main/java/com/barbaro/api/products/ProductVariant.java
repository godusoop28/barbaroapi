package com.barbaro.api.products;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Configuración identificable, persistida sólo cuando se necesita (bajo demanda). */
@Entity
@Table(name = "product_variants")
@Getter
@Setter
public class ProductVariant {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "size_id")
    private Long sizeId;
    @Column(name = "config_key", nullable = false)
    private String configKey;
    @Column(name = "config_code", nullable = false)
    private String configCode;
    @Column(name = "image_file_id")
    private Long imageFileId;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
