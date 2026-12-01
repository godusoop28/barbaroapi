package com.barbaro.api.categories;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CategoryRepository extends JpaRepository<Category, Long> {

    @Query("""
            select c from Category c
            where (:q is null or lower(c.name) like :q escape '\\' or lower(c.code) like :q escape '\\')
              and (:active is null or c.active = :active)
            order by c.sortOrder, c.name
            """)
    List<Category> search(@Param("q") String q, @Param("active") Boolean active);

    Optional<Category> findByCode(String code);

    @Query("select c from Category c where lower(c.name) = lower(:name)")
    Optional<Category> findByNameIgnoreCase(@Param("name") String name);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Category c where c.id = :id")
    Optional<Category> findForUpdate(@Param("id") Long id);

    @Query("select coalesce(max(c.sortOrder), 0) from Category c")
    int maxSortOrder();

    @Query(value = "select category_id, count(*) from products group by category_id", nativeQuery = true)
    List<Object[]> productCounts();

    @Query(value = "select exists(select 1 from products where category_id = :id)", nativeQuery = true)
    boolean hasProducts(@Param("id") Long id);
}
