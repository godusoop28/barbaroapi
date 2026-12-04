package com.barbaro.api.products;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

    Optional<Product> findByBaseCode(String baseCode);

    @Query("""
            select p from Product p
            where (:q is null or lower(p.baseCode) like :q escape '\\' or lower(coalesce(p.name, '')) like :q escape '\\')
              and (:categoryId is null or p.categoryId = :categoryId)
              and (:active is null or p.active = :active)
              and (:materialId is null or exists (
                    select 1 from ProductMaterial pm where pm.productId = p.id and pm.materialId = :materialId))
              and (:supplierId is null or exists (
                    select 1 from com.barbaro.api.suppliers.SupplierProduct sp where sp.productId = p.id and sp.supplierId = :supplierId)
                   or exists (select 1 from ProductCostItem ci where ci.productId = p.id and ci.supplierId = :supplierId))
              and (:costMethod is null or p.costMethod = :costMethod)
            """)
    Page<Product> search(@Param("q") String q, @Param("categoryId") Long categoryId, @Param("active") Boolean active,
                         @Param("materialId") Long materialId, @Param("supplierId") Long supplierId,
                         @Param("costMethod") com.barbaro.api.pricing.PricingModel.CostMethod costMethod, Pageable pageable);

    @Query("select count(p) from Product p where p.active = true")
    long countActive();
}
