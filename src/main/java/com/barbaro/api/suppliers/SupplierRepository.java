package com.barbaro.api.suppliers;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SupplierRepository extends JpaRepository<Supplier, Long> {

    @Query("""
            select s from Supplier s
            where (:q is null or lower(s.tradeName) like :q escape '\\' or lower(coalesce(s.contactName,'')) like :q escape '\\'
                   or lower(coalesce(s.email,'')) like :q escape '\\' or lower(coalesce(s.specialties,'')) like :q escape '\\'
                   or coalesce(s.phone,'') like :q escape '\\')
              and (:active is null or s.active = :active)
            """)
    Page<Supplier> search(@Param("q") String q, @Param("active") Boolean active, Pageable pageable);

    @Query("select s from Supplier s where lower(s.tradeName) = lower(:name)")
    List<Supplier> findByTradeNameIgnoreCase(@Param("name") String name);

    default Optional<Supplier> findFirstByName(String name) {
        return findByTradeNameIgnoreCase(name).stream().findFirst();
    }
}
