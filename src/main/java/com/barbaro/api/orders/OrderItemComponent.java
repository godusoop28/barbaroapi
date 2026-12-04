package com.barbaro.api.orders;

import com.barbaro.api.documents.ComponentSnapshot;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "order_item_components")
@Getter
@Setter
public class OrderItemComponent extends ComponentSnapshot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "order_item_id", nullable = false)
    private Long orderItemId;
}
