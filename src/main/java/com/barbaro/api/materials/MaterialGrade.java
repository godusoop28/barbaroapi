package com.barbaro.api.materials;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** Rango comercial de un tipo de material (ej. Tela → Estándar, Premium, Piel). */
@Entity
@Table(name = "material_grades")
@Getter
@Setter
public class MaterialGrade extends TimestampedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "material_type_id", nullable = false)
    private Long materialTypeId;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String code;
    private String description;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(nullable = false)
    private boolean active = true;
}
