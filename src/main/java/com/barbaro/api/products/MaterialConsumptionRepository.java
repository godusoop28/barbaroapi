package com.barbaro.api.products;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MaterialConsumptionRepository extends JpaRepository<MaterialConsumption, Long> {
    List<MaterialConsumption> findByProductId(Long productId);

    void deleteByProductId(Long productId);

}
