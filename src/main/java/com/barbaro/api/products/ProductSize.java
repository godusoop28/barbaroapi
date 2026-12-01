package com.barbaro.api.products;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Tamaño comercial (ej. 3 plazas, King). Puede tener costo base o precio fijo propios. */
@Entity
@Table(name = "product_sizes")
@Getter
@Setter
public class ProductSize {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(nullable = false)
    private String code;
    @Column(nullable = false)
    private String name;
    @Column(name = "base_cost")
    private BigDecimal baseCost;
    @Column(name = "fixed_price")
    private BigDecimal fixedPrice;
    private BigDecimal length;
    private BigDecimal width;
    private BigDecimal height;
    private BigDecimal depth;
    private BigDecimal diameter;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(nullable = false)
    private boolean active = true;
}
