package com.barbaro.api.quotations;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "quotation_item_options")
@Getter
@Setter
public class QuotationItemOption {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "item_id", nullable = false)
    private Long itemId;
    @Column(name = "attribute_id")
    private Long attributeId;
    @Column(name = "option_id")
    private Long optionId;
    @Column(name = "attribute_name", nullable = false)
    private String attributeName;
    @Column(name = "option_name", nullable = false)
    private String optionName;
    @Column(name = "option_code", nullable = false)
    private String optionCode;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
}
