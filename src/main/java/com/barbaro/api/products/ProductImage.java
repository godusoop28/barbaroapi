package com.barbaro.api.products;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "product_images")
@Getter
@Setter
public class ProductImage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "file_id", nullable = false)
    private Long fileId;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(name = "is_main", nullable = false)
    private boolean main;
    private String caption;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
