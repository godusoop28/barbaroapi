package com.barbaro.api.products;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProductSizeRepository extends JpaRepository<ProductSize, Long> {
    List<ProductSize> findByProductIdOrderBySortOrderAscIdAsc(Long productId);

}
