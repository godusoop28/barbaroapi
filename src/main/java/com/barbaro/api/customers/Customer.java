package com.barbaro.api.customers;

import com.barbaro.api.common.TimestampedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "customers")
@Getter
@Setter
public class Customer extends TimestampedEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "first_name", nullable = false)
    private String firstName;
    @Column(name = "last_name")
    private String lastName;
    @Column(name = "trade_name")
    private String tradeName;
    @Column(name = "legal_name")
    private String legalName;
    private String phone;
    private String whatsapp;
    private String email;
    private String address;
    private String city;
    private String state;
    @Column(name = "postal_code")
    private String postalCode;
    private String rfc;
    @Column(name = "tax_regime")
    private String taxRegime;
    @Column(name = "tax_notes")
    private String taxNotes;
    private String notes;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "created_by")
    private Long createdBy;

    public String displayName() {
        String full = firstName + (lastName == null || lastName.isBlank() ? "" : " " + lastName);
        return tradeName == null || tradeName.isBlank() ? full : full + " (" + tradeName + ")";
    }
}
