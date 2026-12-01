package com.barbaro.api.attributes;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** Opción de una característica (ej. Nogal). Puede vincularse a un material o a un rango comercial. */
@Entity
@Table(name = "attribute_options")
@Getter
@Setter
public class AttributeOption extends TimestampedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "attribute_id", nullable = false)
    private Long attributeId;
    @Column(nullable = false)
    private String code;
    @Column(nullable = false)
    private String name;
    @Column(name = "material_id")
    private Long materialId;
    @Column(name = "material_grade_id")
    private Long materialGradeId;
    @Column(name = "color_hex")
    private String colorHex;
    @Column(name = "image_file_id")
    private Long imageFileId;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(nullable = false)
    private boolean active = true;
}
