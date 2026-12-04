package com.barbaro.api.products;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ProductCostItemRepository extends JpaRepository<ProductCostItem, Long> {
    List<ProductCostItem> findByProductIdOrderBySortOrderAscIdAsc(Long productId);

    List<ProductCostItem> findByProductIdIn(Collection<Long> productIds);

    List<ProductCostItem> findBySupplierIdOrderByProductIdAscSortOrderAsc(Long supplierId);
}
