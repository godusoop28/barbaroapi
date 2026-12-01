package com.barbaro.api.suppliers;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Objects;

/** Relación proveedor ↔ producto con costo específico opcional. */
@Entity
@Table(name = "supplier_products")
@IdClass(SupplierProduct.Key.class)
@Getter
@Setter
public class SupplierProduct {
    @Id
    @Column(name = "supplier_id")
    private Long supplierId;
    @Id
    @Column(name = "product_id")
    private Long productId;
    private BigDecimal cost;
    @Column(name = "lead_time_days")
    private Integer leadTimeDays;
    private String notes;

    public static class Key implements Serializable {
        private Long supplierId;
        private Long productId;

        public Key() {}

        public Key(Long supplierId, Long productId) {
            this.supplierId = supplierId;
            this.productId = productId;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(k.supplierId, supplierId) && Objects.equals(k.productId, productId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(supplierId, productId);
        }
    }
}
