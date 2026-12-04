package com.barbaro.api.files;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface StoredFileRepository extends JpaRepository<StoredFile, Long> {
    java.util.Optional<StoredFile> findFirstByStorageKeyOrStorageKeyEndingWith(String key, String suffix);

    java.util.Optional<StoredFile> findFirstByContentHashAndPurposeOrderByIdAsc(String contentHash, StoredFile.Purpose purpose);

    @Query("select f from StoredFile f where f.linked = false and f.createdAt < :limit")
    List<StoredFile> findOrphans(@Param("limit") Instant limit);

    @Query(value = "select exists(select 1 from customer_payments where attachment_id = :id)", nativeQuery = true)
    boolean usedByCustomerPayment(@Param("id") Long id);

    @Query(value = "select exists(select 1 from supplier_payments where attachment_id = :id)", nativeQuery = true)
    boolean usedBySupplierPayment(@Param("id") Long id);

    @Query(value = "select exists(select 1 from quotation_items where image_file_id = :id)", nativeQuery = true)
    boolean usedByQuotation(@Param("id") Long id);
}
