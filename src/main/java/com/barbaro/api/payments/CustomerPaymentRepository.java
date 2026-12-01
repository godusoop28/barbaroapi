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

public interface CustomerPaymentRepository extends JpaRepository<CustomerPayment, Long> {
    List<CustomerPayment> findByOrderIdOrderByPaymentDateAscIdAsc(Long orderId);

    Optional<CustomerPayment> findByIdempotencyKey(String key);

    @Query(value = "select coalesce(sum(amount), 0) from customer_payments where order_id = :orderId and status = 'VALID'", nativeQuery = true)
    BigDecimal sumValid(@Param("orderId") Long orderId);

    @Query("""
            select p from CustomerPayment p
            where (:customerId is null or p.customerId = :customerId)
              and (:orderId is null or p.orderId = :orderId)
              and (:method is null or p.method = :method)
              and (:status is null or p.status = :status)
              and (cast(:from as date) is null or p.paymentDate >= :from)
              and (cast(:to as date) is null or p.paymentDate <= :to)
            """)
    Page<CustomerPayment> search(@Param("customerId") Long customerId, @Param("orderId") Long orderId,
                                 @Param("method") PaymentEnums.Method method, @Param("status") PaymentEnums.Status status,
                                 @Param("from") LocalDate from, @Param("to") LocalDate to, Pageable pageable);
}
