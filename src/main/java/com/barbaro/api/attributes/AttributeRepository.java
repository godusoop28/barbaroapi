package com.barbaro.api.attributes;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AttributeRepository extends JpaRepository<Attribute, Long> {
    List<Attribute> findAllByOrderBySortOrderAscNameAsc();

    Optional<Attribute> findByCode(String code);

    @Query("select a from Attribute a where lower(a.name) = lower(:name)")
    Optional<Attribute> findByNameIgnoreCase(@Param("name") String name);
}
