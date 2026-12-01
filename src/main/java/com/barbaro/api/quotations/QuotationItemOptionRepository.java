package com.barbaro.api.quotations;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface QuotationItemOptionRepository extends JpaRepository<QuotationItemOption, Long> {
    List<QuotationItemOption> findByItemIdInOrderBySortOrderAscIdAsc(Collection<Long> itemIds);
}
