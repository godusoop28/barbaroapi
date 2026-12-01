package com.barbaro.api.orders;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OrderSupplierRepository extends JpaRepository<OrderSupplier, Long> {
    List<OrderSupplier> findByOrderIdOrderByIdAsc(Long orderId);

    List<OrderSupplier> findBySupplierIdOrderByIdDesc(Long supplierId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from OrderSupplier s where s.id = :id")
    Optional<OrderSupplier> findForUpdate(@Param("id") Long id);
}
