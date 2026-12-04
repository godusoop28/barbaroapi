package com.barbaro.api.quotations;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface QuotationItemComponentRepository extends JpaRepository<QuotationItemComponent, Long> {
    List<QuotationItemComponent> findByItemIdInOrderBySortOrderAscIdAsc(Collection<Long> itemIds);

    List<QuotationItemComponent> findByItemIdOrderBySortOrderAscIdAsc(Long itemId);
}
