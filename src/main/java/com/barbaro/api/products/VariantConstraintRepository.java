package com.barbaro.api.products;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VariantConstraintRepository extends JpaRepository<VariantConstraint, Long> {
    List<VariantConstraint> findByProductId(Long productId);

    void deleteByProductId(Long productId);

}
