package com.barbaro.api.quotations;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface QuotationItemRepository extends JpaRepository<QuotationItem, Long> {
    List<QuotationItem> findByQuotationIdOrderBySortOrderAscIdAsc(Long quotationId);

    void deleteByQuotationId(Long quotationId);

    List<QuotationItem> findByQuotationIdIn(Collection<Long> ids);
}
