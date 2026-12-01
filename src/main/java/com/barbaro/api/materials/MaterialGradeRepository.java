package com.barbaro.api.materials;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MaterialGradeRepository extends JpaRepository<MaterialGrade, Long> {
    List<MaterialGrade> findByMaterialTypeIdOrderBySortOrderAscNameAsc(Long typeId);

    List<MaterialGrade> findAllByOrderBySortOrderAscNameAsc();

    Optional<MaterialGrade> findByMaterialTypeIdAndCode(Long typeId, String code);
}
