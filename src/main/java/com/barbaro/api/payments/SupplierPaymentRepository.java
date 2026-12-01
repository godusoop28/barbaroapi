package com.barbaro.api.payments;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SupplierPaymentRepository extends JpaRepository<SupplierPayment, Long> {
    List<SupplierPayment> findByOrderIdOrderByPaymentDateAscIdAsc(Long orderId);

    List<SupplierPayment> findByOrderSupplierIdOrderByPaymentDateAscIdAsc(Long orderSupplierId);

    Optional<SupplierPayment> findByIdempotencyKey(String key);

    @Query(value = "select coalesce(sum(amount), 0) from supplier_payments where order_supplier_id = :id and status = 'VALID'", nativeQuery = true)
    BigDecimal sumValid(@Param("id") Long orderSupplierId);

    @Query("""
            select p from SupplierPayment p
            where (:supplierId is null or p.supplierId = :supplierId)
              and (:orderId is null or p.orderId = :orderId)
              and (:method is null or p.method = :method)
              and (:status is null or p.status = :status)
              and (cast(:from as date) is null or p.paymentDate >= :from)
              and (cast(:to as date) is null or p.paymentDate <= :to)
            """)
    Page<SupplierPayment> search(@Param("supplierId") Long supplierId, @Param("orderId") Long orderId,
                                 @Param("method") PaymentEnums.Method method, @Param("status") PaymentEnums.Status status,
                                 @Param("from") LocalDate from, @Param("to") LocalDate to, Pageable pageable);
}
