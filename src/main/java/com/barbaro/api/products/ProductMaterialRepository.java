package com.barbaro.api.products;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ProductMaterialRepository extends JpaRepository<ProductMaterial, Long> {
    List<ProductMaterial> findByProductIdOrderBySortOrderAscIdAsc(Long productId);

    List<ProductMaterial> findByProductIdIn(Collection<Long> productIds);

    long countByMaterialId(Long materialId);

    @Query("select count(distinct pm.productId) from ProductMaterial pm where pm.materialId = :materialId")
    long countProductsUsing(@Param("materialId") Long materialId);

    @Modifying
    @Query("delete from ProductMaterial pm where pm.productId = :productId")
    void deleteByProductId(@Param("productId") Long productId);
}
