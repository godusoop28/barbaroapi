package com.barbaro.api.products;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.util.HashSet;
import java.util.Set;

/** Característica habilitada para un producto, con sus opciones permitidas. */
@Entity
@Table(name = "product_attributes")
@Getter
@Setter
public class ProductAttribute {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "attribute_id", nullable = false)
    private Long attributeId;
    @Column(nullable = false)
    private boolean required = true;
    @Column(name = "default_option_id")
    private Long defaultOptionId;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "product_attribute_options", joinColumns = @JoinColumn(name = "product_attribute_id"))
    private Set<AllowedOption> options = new HashSet<>();

    @Embeddable
    @Getter
    @Setter
    public static class AllowedOption {
        @Column(name = "option_id", nullable = false)
        private Long optionId;
        @Column(nullable = false)
        private boolean active = true;

        public AllowedOption() {}

        public AllowedOption(Long optionId, boolean active) {
            this.optionId = optionId;
            this.active = active;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof AllowedOption a && a.optionId.equals(optionId);
        }

        @Override
        public int hashCode() {
            return optionId.hashCode();
        }
    }
}
