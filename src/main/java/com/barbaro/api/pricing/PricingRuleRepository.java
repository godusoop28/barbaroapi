package com.barbaro.api.pricing;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface PricingRuleRepository extends JpaRepository<PricingRule, Long> {

    /** Reglas activas de un conjunto de materiales: globales o del producto indicado. */
    @Query("""
            select r from PricingRule r
            where r.active = true and r.targetType = com.barbaro.api.pricing.PricingModel.TargetType.MATERIAL
              and r.materialId in :materialIds
              and (r.productId is null or r.productId = :productId)
            """)
    List<PricingRule> findForMaterials(@Param("productId") Long productId, @Param("materialIds") Collection<Long> materialIds);

    @Query("""
            select r from PricingRule r
            where (:q is null or lower(r.name) like :q escape '\\')
              and (:productId is null or r.productId = :productId)
              and (:active is null or r.active = :active)
              and (:materialId is null or r.materialId = :materialId)
            """)
    Page<PricingRule> search(@Param("q") String q, @Param("productId") Long productId, @Param("active") Boolean active,
                             @Param("materialId") Long materialId, Pageable pageable);

    @Query("""
            select r from PricingRule r
            where r.active = true and r.materialId = :materialId
              and ((:productId is null and r.productId is null) or r.productId = :productId)
            """)
    List<PricingRule> findSameScope(@Param("materialId") Long materialId, @Param("productId") Long productId);
}
