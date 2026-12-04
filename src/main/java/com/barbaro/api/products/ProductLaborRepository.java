package com.barbaro.api.products;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ProductLaborRepository extends JpaRepository<ProductLabor, Long> {
    List<ProductLabor> findByProductIdOrderBySortOrderAscIdAsc(Long productId);

    List<ProductLabor> findByProductIdIn(Collection<Long> productIds);
}
