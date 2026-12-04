package com.barbaro.api.products;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ProductOptionRepository extends JpaRepository<ProductOption, Long> {
    List<ProductOption> findByProductIdOrderBySortOrderAscIdAsc(Long productId);

    List<ProductOption> findByProductIdIn(Collection<Long> productIds);
}
