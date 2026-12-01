package com.barbaro.api.attributes;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/** Característica configurable (ej. Madera, Tapicería, Acabado, Forma). */
@Entity
@Table(name = "attributes")
@Getter
@Setter
public class Attribute extends TimestampedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String code;
    private String description;
    @Column(name = "material_type_id")
    private Long materialTypeId;
    /** Si es verdadero, cada opción elegida debe tener una regla de precio (o ser la estándar incluida). */
    @Column(name = "affects_price", nullable = false)
    private boolean affectsPrice = true;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
