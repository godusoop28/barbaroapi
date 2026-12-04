package com.barbaro.api.suppliers;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "suppliers")
@Getter
@Setter
public class Supplier extends TimestampedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "trade_name", nullable = false)
    private String tradeName;
    @Column(name = "legal_name")
    private String legalName;
    @Column(name = "contact_name")
    private String contactName;
    private String phone;
    private String email;
    private String address;
    private String specialties;
    @Column(name = "payment_terms")
    private String paymentTerms;
    @Column(name = "lead_time_days")
    private Integer leadTimeDays;
    private String notes;
    @Column(nullable = false)
    private boolean active = true;
    /** Servicio que presta (CARPENTRY, UPHOLSTERY, FREIGHT, PACKAGING, MATERIALS, OTHER). null = pendiente de clasificar. */
    @Column(name = "service_type")
    private String serviceType;
}
