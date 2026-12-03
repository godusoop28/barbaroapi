package com.barbaro.api.orders;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "order_items")
@Getter
@Setter
public class OrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "order_id", nullable = false)
    private Long orderId;
    @Column(name = "quotation_item_id")
    private Long quotationItemId;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(name = "product_id", nullable = false)
    private Long productId;
    @Column(name = "product_name", nullable = false)
    private String productName;
    @Column(name = "base_code", nullable = false)
    private String baseCode;
    @Column(name = "config_code", nullable = false)
    private String configCode;
    private String description;
    @Column(name = "options_text")
    private String optionsText;
    @Column(name = "dimensions_text")
    private String dimensionsText;
    @Column(name = "image_url")
    private String imageUrl;
    @Column(nullable = false)
    private int quantity;
    @Column(name = "unit_price", nullable = false)
    private BigDecimal unitPrice;
    @Column(name = "net_amount", nullable = false)
    private BigDecimal netAmount;
    @Column(name = "unit_cost")
    private BigDecimal unitCost;
    @Column(name = "category_name")
    private String categoryName;
    @Column(name = "image_file_id")
    private Long imageFileId;
    @Column(name = "gross_amount")
    private BigDecimal grossAmount;
    @Column(name = "discount_amount", nullable = false)
    private BigDecimal discountAmount = BigDecimal.ZERO;
    @jakarta.persistence.Embedded
    private com.barbaro.api.documents.LineSnapshot snapshot = new com.barbaro.api.documents.LineSnapshot();
}
