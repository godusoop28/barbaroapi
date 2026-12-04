package com.barbaro.api.quotations;

import com.barbaro.api.documents.ComponentSnapshot;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "quotation_item_components")
@Getter
@Setter
public class QuotationItemComponent extends ComponentSnapshot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "item_id", nullable = false)
    private Long itemId;
}
