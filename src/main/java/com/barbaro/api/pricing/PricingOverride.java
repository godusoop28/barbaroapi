package com.barbaro.api.pricing;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Precio (o costo) especial autorizado para una configuración exacta. */
@Entity
@Table(name = "product_pricing_overrides")
@Getter
@Setter
public class PricingOverride extends TimestampedEntity {
    public enum PriceType { SALE_PRICE, COST }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "config_key", nullable = false)
    private String configKey;
    @Column(name = "config_code", nullable = false)
    private String configCode;
    @Enumerated(EnumType.STRING)
    @Column(name = "price_type", nullable = false)
    private PriceType priceType;
    @Column(nullable = false)
    private BigDecimal amount;
    @Column(nullable = false)
    private String reason;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "created_by")
    private Long createdBy;
}
