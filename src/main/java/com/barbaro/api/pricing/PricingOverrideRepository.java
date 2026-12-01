package com.barbaro.api.pricing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PricingOverrideRepository extends JpaRepository<PricingOverride, Long> {
    List<PricingOverride> findByProductIdOrderByCreatedAtDesc(Long productId);

    Optional<PricingOverride> findByProductIdAndConfigKeyAndPriceTypeAndActiveTrue(Long productId, String configKey,
                                                                                  PricingOverride.PriceType type);
}
