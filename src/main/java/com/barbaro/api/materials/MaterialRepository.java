package com.barbaro.api.materials;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MaterialRepository extends JpaRepository<Material, Long> {

    @Query("""
            select m from Material m
            where (:q is null or lower(m.name) like :q escape '\\')
              and (:typeId is null or m.materialTypeId = :typeId)
              and (:supplierId is null or m.supplierId = :supplierId)
              and (:active is null or m.active = :active)
              and (:onlyPending = false or m.unitPrice is null)
              and (:onlyPriced = false or m.unitPrice is not null)
            """)
    Page<Material> search(@Param("q") String q, @Param("typeId") Long typeId, @Param("supplierId") Long supplierId,
                          @Param("active") Boolean active, @Param("onlyPending") boolean onlyPending, @Param("onlyPriced") boolean onlyPriced,
                          Pageable pageable);

    long countByMaterialTypeId(Long typeId);

    java.util.List<Material> findByMaterialTypeIdInAndActiveTrueOrderByNameAsc(java.util.Collection<Long> typeIds);

    java.util.List<Material> findByMaterialTypeId(Long typeId);

    boolean existsByMaterialTypeIdAndNameIgnoreCase(Long typeId, String name);

    @Query("select count(m) > 0 from Material m where m.materialTypeId = :typeId and lower(m.name) = lower(:name) and m.id <> :id")
    boolean existsOther(@Param("typeId") Long typeId, @Param("name") String name, @Param("id") Long id);
}
