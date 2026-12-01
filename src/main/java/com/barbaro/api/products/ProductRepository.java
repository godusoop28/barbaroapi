package com.barbaro.api.products;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

    Optional<Product> findByBaseCode(String baseCode);

    @Query("""
            select p from Product p
            where (:q is null or lower(p.name) like :q escape '\\' or lower(p.baseCode) like :q escape '\\'
                   or exists (select 1 from ProductVariant v where v.productId = p.id and lower(v.configCode) like :q escape '\\'))
              and (:categoryId is null or p.categoryId = :categoryId)
              and (:active is null or p.active = :active)
              and (:materialId is null or exists (
                    select 1 from ProductAttribute pa join pa.options ao, com.barbaro.api.attributes.AttributeOption o
                    where pa.productId = p.id and o.id = ao.optionId and o.materialId = :materialId))
              and (:supplierId is null or exists (
                    select 1 from com.barbaro.api.suppliers.SupplierProduct sp where sp.productId = p.id and sp.supplierId = :supplierId))
            """)
    Page<Product> search(@Param("q") String q, @Param("categoryId") Long categoryId, @Param("active") Boolean active,
                         @Param("materialId") Long materialId, @Param("supplierId") Long supplierId, Pageable pageable);

    /** Productos cuyo código base es prefijo del código buscado (para interpretar códigos completos). */
    @Query("select p from Product p where :code like concat(p.baseCode, '%') order by length(p.baseCode) desc")
    List<Product> findByCodePrefix(@Param("code") String code);

    @Query("select count(p) from Product p where p.active = true")
    long countActive();
}
