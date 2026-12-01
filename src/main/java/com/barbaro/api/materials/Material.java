package com.barbaro.api.materials;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "materials")
@Getter
@Setter
public class Material extends TimestampedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String code;
    @Column(nullable = false)
    private String name;
    @Column(name = "material_type_id", nullable = false)
    private Long materialTypeId;
    @Column(name = "grade_id")
    private Long gradeId;
    private String description;
    @Column(name = "image_file_id")
    private Long imageFileId;
    @Column(name = "color_hex")
    private String colorHex;
    @Column(name = "unit_code", nullable = false)
    private String unitCode;
    @Column(name = "unit_price", nullable = false)
    private BigDecimal unitPrice = BigDecimal.ZERO;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency = "MXN";
    @Column(name = "supplier_id")
    private Long supplierId;
    @Column(nullable = false)
    private boolean active = true;
    private String notes;
}
