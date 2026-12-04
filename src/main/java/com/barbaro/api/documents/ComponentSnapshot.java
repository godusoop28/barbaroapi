package com.barbaro.api.documents;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Copia histórica de un concepto de la partida: mano de obra fija, opción elegida, material fijo, flete o emplaye,
 * con el material, el consumo y el precio usados al calcular. No tiene llaves hacia la configuración vigente del
 * producto: los cambios posteriores de precios o de la ficha no alteran cotizaciones ni pedidos.
 */
@MappedSuperclass
@Getter
@Setter
public abstract class ComponentSnapshot {
    public enum Kind { LABOR, OPTION, MATERIAL, FREIGHT, PACKAGING }

    @Column(nullable = false)
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    private Kind kind;
    private String concept;
    @Column(name = "option_id")
    private Long optionId;
    @Column(nullable = false)
    private String label;
    @Column(name = "material_id")
    private Long materialId;
    @Column(name = "material_name")
    private String materialName;
    @Column(name = "material_type_name")
    private String materialTypeName;
    @Column(name = "supplier_id")
    private Long supplierId;
    @Column(name = "supplier_name")
    private String supplierName;
    private BigDecimal quantity;
    @Column(name = "unit_code")
    private String unitCode;
    @Column(name = "unit_price")
    private BigDecimal unitPrice;
    private BigDecimal amount;
    @Column(name = "charge_mode")
    private String chargeMode;
    @Column(nullable = false)
    private boolean fixed;
    @Column(nullable = false)
    private boolean adjusted;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public void copyFrom(ComponentSnapshot s) {
        kind = s.kind;
        concept = s.concept;
        optionId = s.optionId;
        label = s.label;
        materialId = s.materialId;
        materialName = s.materialName;
        materialTypeName = s.materialTypeName;
        supplierId = s.supplierId;
        supplierName = s.supplierName;
        quantity = s.quantity;
        unitCode = s.unitCode;
        unitPrice = s.unitPrice;
        amount = s.amount;
        chargeMode = s.chargeMode;
        fixed = s.fixed;
        adjusted = s.adjusted;
        sortOrder = s.sortOrder;
    }
}
