package com.barbaro.api.products;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, Long> {
    java.util.Optional<ProductVariant> findByProductIdAndConfigKey(Long productId, String configKey);

    java.util.Optional<ProductVariant> findByConfigCode(String code);

    org.springframework.data.domain.Page<ProductVariant> findByProductIdOrderByCreatedAtDesc(Long productId, org.springframework.data.domain.Pageable p);

}
