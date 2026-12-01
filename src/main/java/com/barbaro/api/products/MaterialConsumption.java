package com.barbaro.api.products;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Consumo de material de una característica para un producto (opcionalmente por tamaño).
 * Ej. Sofá 001, tamaño 3P, Tapicería: 11 metros lineales.
 * includedInBase indica si el costo base YA incluye el material estándar (standardOptionId):
 * en ese caso las reglas de sustitución sólo aplican la diferencia.
 */
@Entity
@Table(name = "product_material_consumptions")
@Getter
@Setter
public class MaterialConsumption {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "size_id")
    private Long sizeId;
    @Column(name = "attribute_id", nullable = false)
    private Long attributeId;
    @Column(nullable = false)
    private BigDecimal quantity;
    @Column(name = "unit_code", nullable = false)
    private String unitCode;
    @Column(name = "included_in_base", nullable = false)
    private boolean includedInBase;
    @Column(name = "standard_option_id")
    private Long standardOptionId;
    private String notes;
}
