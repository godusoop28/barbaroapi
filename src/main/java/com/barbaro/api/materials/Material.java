package com.barbaro.api.materials;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Material o servicio de fabricación. unitPrice NULL = precio pendiente de configurar (distinto de cero).
 * Columnas históricas conservadas sin uso activo: code, grade_id, description, color_hex, notes.
 */
@Entity
@Table(name = "materials")
@Getter
@Setter
public class Material extends TimestampedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String name;
    @Column(name = "material_type_id", nullable = false)
    private Long materialTypeId;
    @Column(name = "image_file_id")
    private Long imageFileId;
    @Column(name = "unit_code", nullable = false)
    private String unitCode;
    @Column(name = "unit_price")
    private BigDecimal unitPrice;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency = "MXN";
    @Column(name = "supplier_id")
    private Long supplierId;
    @Column(nullable = false)
    private boolean active = true;
}
