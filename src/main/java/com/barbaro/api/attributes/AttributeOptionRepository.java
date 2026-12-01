package com.barbaro.api.attributes;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AttributeOptionRepository extends JpaRepository<AttributeOption, Long> {
    List<AttributeOption> findByAttributeIdOrderBySortOrderAscNameAsc(Long attributeId);

    List<AttributeOption> findByAttributeIdInOrderBySortOrderAscNameAsc(Collection<Long> attributeIds);

    List<AttributeOption> findAllByOrderBySortOrderAscNameAsc();

    Optional<AttributeOption> findByAttributeIdAndCode(Long attributeId, String code);
}
