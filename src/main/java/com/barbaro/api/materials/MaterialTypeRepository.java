package com.barbaro.api.materials;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MaterialTypeRepository extends JpaRepository<MaterialType, Long> {
    List<MaterialType> findAllByOrderBySortOrderAscNameAsc();

    Optional<MaterialType> findByCode(String code);

    @Query("select t from MaterialType t where lower(t.name) = lower(:name)")
    Optional<MaterialType> findByNameIgnoreCase(@Param("name") String name);
}
