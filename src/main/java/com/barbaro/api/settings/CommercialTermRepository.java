package com.barbaro.api.settings;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CommercialTermRepository extends JpaRepository<CommercialTerm, Long> {
    List<CommercialTerm> findAllByOrderBySortOrderAscIdAsc();

    List<CommercialTerm> findByActiveTrueOrderBySortOrderAscIdAsc();
}
