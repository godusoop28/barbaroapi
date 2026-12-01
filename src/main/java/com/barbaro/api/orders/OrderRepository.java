package com.barbaro.api.orders;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    @Query("""
            select o from Order o
            where (:q is null or lower(o.folio) like :q escape '\\' or lower(o.customerName) like :q escape '\\')
              and (:customerId is null or o.customerId = :customerId)
              and (:allStatuses = true or o.status in :statuses)
              and (:allFinancial = true or o.financialStatus in :financial)
              and (cast(:from as timestamp) is null or o.createdAt >= :from)
              and (cast(:to as timestamp) is null or o.createdAt < :to)
              and (:supplierId is null or exists (select 1 from OrderSupplier os where os.orderId = o.id and os.supplierId = :supplierId))
            """)
    Page<Order> search(@Param("q") String q, @Param("customerId") Long customerId,
                       @Param("allStatuses") boolean allStatuses, @Param("statuses") Collection<Order.Status> statuses,
                       @Param("allFinancial") boolean allFinancial, @Param("financial") Collection<Order.FinancialStatus> financial,
                       @Param("from") Instant from, @Param("to") Instant to, @Param("supplierId") Long supplierId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findForUpdate(@Param("id") Long id);

    Optional<Order> findByQuotationId(Long quotationId);
}
