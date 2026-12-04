package com.barbaro.api.orders;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface OrderItemComponentRepository extends JpaRepository<OrderItemComponent, Long> {
    List<OrderItemComponent> findByOrderItemIdInOrderBySortOrderAscIdAsc(Collection<Long> itemIds);
}
