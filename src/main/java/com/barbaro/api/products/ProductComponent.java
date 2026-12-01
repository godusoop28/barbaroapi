package com.barbaro.api.products;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Desglose opcional del costo base (madera, tapicería, mano de obra...). */
@Entity
@Table(name = "product_components")
@Getter
@Setter
public class ProductComponent {
    public enum Type { WOOD, UPHOLSTERY, LABOR, HARDWARE, STONE, FINISH, OTHER }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Enumerated(EnumType.STRING)
    @Column(name = "component_type", nullable = false)
    private Type componentType;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private BigDecimal cost;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
