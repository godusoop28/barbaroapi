package com.barbaro.api.quotations;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Partida con snapshot histórico: no se recalcula al cambiar precios de materiales. */
@Entity
@Table(name = "quotation_items")
@Getter
@Setter
public class QuotationItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "quotation_id", nullable = false)
    private Long quotationId;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "variant_id")
    private Long variantId;
    @Column(name = "size_id")
    private Long sizeId;
    @Column(name = "product_name", nullable = false)
    private String productName;
    @Column(name = "category_name", nullable = false)
    private String categoryName;
    @Column(name = "base_code", nullable = false)
    private String baseCode;
    @Column(name = "config_code", nullable = false)
    private String configCode;
    @Column(name = "image_file_id")
    private Long imageFileId;
    @Column(name = "image_url")
    private String imageUrl;
    private String description;
    @Column(name = "dimensions_text")
    private String dimensionsText;
    @Column(name = "size_name")
    private String sizeName;
    @Column(nullable = false)
    private int quantity;
    @Column(name = "unit_price", nullable = false)
    private BigDecimal unitPrice;
    @Column(name = "discount_type")
    private String discountType;
    @Column(name = "discount_value", nullable = false)
    private BigDecimal discountValue = BigDecimal.ZERO;
    @Column(name = "discount_amount", nullable = false)
    private BigDecimal discountAmount = BigDecimal.ZERO;
    @Column(name = "gross_amount", nullable = false)
    private BigDecimal grossAmount;
    @Column(name = "net_amount", nullable = false)
    private BigDecimal netAmount;
    @Column(name = "separate_freight", nullable = false)
    private BigDecimal separateFreight = BigDecimal.ZERO;
    @Column(name = "separate_packaging", nullable = false)
    private BigDecimal separatePackaging = BigDecimal.ZERO;
    @Column(name = "unit_cost")
    private BigDecimal unitCost;
    @Column(name = "total_cost")
    private BigDecimal totalCost;
    /** Personalización de la partida (JSON): tela, consumos, costos, precio especial. Nunca modifica el producto. */
    @Column(name = "pricing_overrides")
    private String pricingOverrides;
    @Column(name = "pricing_snapshot")
    private String pricingSnapshot;
    @jakarta.persistence.Embedded
    private com.barbaro.api.documents.LineSnapshot snapshot = new com.barbaro.api.documents.LineSnapshot();
}
