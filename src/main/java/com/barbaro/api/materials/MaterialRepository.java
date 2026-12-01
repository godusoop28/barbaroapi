package com.barbaro.api.materials;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MaterialRepository extends JpaRepository<Material, Long> {

    Optional<Material> findByCode(String code);

    @Query("""
            select m from Material m
            where (:q is null or lower(m.name) like :q escape '\\' or lower(m.code) like :q escape '\\')
              and (:typeId is null or m.materialTypeId = :typeId)
              and (:gradeId is null or m.gradeId = :gradeId)
              and (:supplierId is null or m.supplierId = :supplierId)
              and (:active is null or m.active = :active)
            """)
    Page<Material> search(@Param("q") String q, @Param("typeId") Long typeId, @Param("gradeId") Long gradeId,
                          @Param("supplierId") Long supplierId, @Param("active") Boolean active, Pageable pageable);

    long countByMaterialTypeId(Long typeId);

    long countByGradeId(Long gradeId);
}
