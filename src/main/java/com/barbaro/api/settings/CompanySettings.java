package com.barbaro.api.settings;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "company_settings")
@Getter
@Setter
public class CompanySettings {
    @Id
    private Short id;
    @Column(name = "trade_name", nullable = false)
    private String tradeName;
    @Column(name = "legal_name")
    private String legalName;
    private String phone;
    private String email;
    private String address;
    private String rfc;
    @Column(name = "tax_info")
    private String taxInfo;
    private String website;
    @Column(name = "logo_file_id")
    private Long logoFileId;
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "tax_rate", nullable = false)
    private BigDecimal taxRate;
    @Column(name = "markup_strategy")
    private String markupStrategy;
    @Column(name = "markup_percent")
    private BigDecimal markupPercent;
    @Column(name = "max_discount_percent", nullable = false)
    private BigDecimal maxDiscountPercent;
    @Column(name = "quotation_validity_days", nullable = false)
    private int quotationValidityDays;
    @Column(name = "advance_percent", nullable = false)
    private BigDecimal advancePercent;
    @Column(name = "default_manufacturing_days")
    private Integer defaultManufacturingDays;
    @Column(name = "allow_customer_credit", nullable = false)
    private boolean allowCustomerCredit;
    @Column(name = "freight_taxable", nullable = false)
    private boolean freightTaxable;
    @Column(name = "quotation_footer_note")
    private String quotationFooterNote;
    @Column(nullable = false)
    private String timezone;
    @Column(name = "updated_by")
    private Long updatedBy;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private Long version;

    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }
}
