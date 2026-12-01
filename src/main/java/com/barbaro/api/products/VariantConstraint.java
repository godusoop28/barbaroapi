package com.barbaro.api.products;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** Combinación no permitida: opción A con opción B, u opción A con un tamaño. */
@Entity
@Table(name = "variant_constraints")
@Getter
@Setter
public class VariantConstraint {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "option_a_id", nullable = false)
    private Long optionAId;
    @Column(name = "option_b_id")
    private Long optionBId;
    @Column(name = "size_id")
    private Long sizeId;
    @Column(nullable = false)
    private String reason;
}
