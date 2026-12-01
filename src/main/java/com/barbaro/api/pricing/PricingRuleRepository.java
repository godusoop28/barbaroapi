package com.barbaro.api.pricing;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface PricingRuleRepository extends JpaRepository<PricingRule, Long> {

    /** Reglas activas candidatas para un conjunto de opciones, materiales y rangos. */
    @Query("""
            select r from PricingRule r
            where r.active = true
              and (r.productId is null or r.productId = :productId)
              and ((r.optionId in :optionIds) or (r.materialId in :materialIds) or (r.gradeId in :gradeIds))
            """)
    List<PricingRule> findCandidates(@Param("productId") Long productId, @Param("optionIds") Collection<Long> optionIds,
                                     @Param("materialIds") Collection<Long> materialIds, @Param("gradeIds") Collection<Long> gradeIds);

    @Query("""
            select r from PricingRule r
            where (:q is null or lower(r.name) like :q escape '\\')
              and (:targetType is null or r.targetType = :targetType)
              and (:productId is null or r.productId = :productId)
              and (:active is null or r.active = :active)
              and (:optionId is null or r.optionId = :optionId)
              and (:materialId is null or r.materialId = :materialId)
              and (:gradeId is null or r.gradeId = :gradeId)
            """)
    Page<PricingRule> search(@Param("q") String q, @Param("targetType") PricingModel.TargetType targetType,
                             @Param("productId") Long productId, @Param("active") Boolean active,
                             @Param("optionId") Long optionId, @Param("materialId") Long materialId,
                             @Param("gradeId") Long gradeId, Pageable pageable);

    @Query("""
            select r from PricingRule r
            where r.active = true and r.targetType = :targetType
              and ((:targetType = com.barbaro.api.pricing.PricingModel.TargetType.OPTION and r.optionId = :targetId)
                or (:targetType = com.barbaro.api.pricing.PricingModel.TargetType.MATERIAL and r.materialId = :targetId)
                or (:targetType = com.barbaro.api.pricing.PricingModel.TargetType.GRADE and r.gradeId = :targetId))
              and ((:productId is null and r.productId is null) or r.productId = :productId)
              and ((:sizeId is null and r.sizeId is null) or r.sizeId = :sizeId)
            """)
    List<PricingRule> findSameScope(@Param("targetType") PricingModel.TargetType targetType, @Param("targetId") Long targetId,
                                    @Param("productId") Long productId, @Param("sizeId") Long sizeId);

    List<PricingRule> findByProductId(Long productId);
}
