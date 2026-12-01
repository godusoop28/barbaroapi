package com.barbaro.api.quotations;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface QuotationRepository extends JpaRepository<Quotation, Long> {

    @Query("""
            select q from Quotation q
            where (:q is null or lower(q.folio) like :q escape '\\' or lower(q.customerName) like :q escape '\\')
              and (:customerId is null or q.customerId = :customerId)
              and (:allStatuses = true or q.status in :statuses)
              and (cast(:from as date) is null or q.quoteDate >= :from)
              and (cast(:to as date) is null or q.quoteDate <= :to)
            """)
    Page<Quotation> search(@Param("q") String q, @Param("customerId") Long customerId,
                           @Param("allStatuses") boolean allStatuses, @Param("statuses") Collection<Quotation.Status> statuses,
                           @Param("from") LocalDate from, @Param("to") LocalDate to, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from Quotation q where q.id = :id")
    Optional<Quotation> findForUpdate(@Param("id") Long id);

    List<Quotation> findByRootIdOrderByRevisionNumberAsc(Long rootId);

    @Query("select coalesce(max(q.revisionNumber), 0) from Quotation q where q.rootId = :rootId or q.id = :rootId")
    int maxRevision(@Param("rootId") Long rootId);

    @Modifying
    @Query("""
            update Quotation q set q.status = com.barbaro.api.quotations.Quotation.Status.EXPIRED, q.statusReason = 'Vigencia vencida', q.updatedAt = :now
            where q.status in (com.barbaro.api.quotations.Quotation.Status.ISSUED, com.barbaro.api.quotations.Quotation.Status.SENT)
              and q.validUntil < :today
            """)
    int expireOverdue(@Param("today") LocalDate today, @Param("now") Instant now);
}
