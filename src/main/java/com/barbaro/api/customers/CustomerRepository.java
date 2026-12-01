package com.barbaro.api.customers;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    @Query(value = """
            select c.* from customers c
            where (cast(:q as text) is null
                   or lower(c.first_name || ' ' || coalesce(c.last_name, '')) like :q escape '\\'
                   or lower(coalesce(c.trade_name, '')) like :q escape '\\'
                   or lower(coalesce(c.legal_name, '')) like :q escape '\\'
                   or lower(coalesce(c.email, '')) like :q escape '\\'
                   or regexp_replace(coalesce(c.phone, '') || ' ' || coalesce(c.whatsapp, ''), '[^0-9]', '', 'g') like :digits
                   or exists (select 1 from quotations q where q.customer_id = c.id and lower(q.folio) like :q escape '\\')
                   or exists (select 1 from orders o where o.customer_id = c.id and lower(o.folio) like :q escape '\\'))
              and (cast(:active as boolean) is null or c.active = :active)
            """,
            countQuery = """
            select count(*) from customers c
            where (cast(:q as text) is null
                   or lower(c.first_name || ' ' || coalesce(c.last_name, '')) like :q escape '\\'
                   or lower(coalesce(c.trade_name, '')) like :q escape '\\'
                   or lower(coalesce(c.legal_name, '')) like :q escape '\\'
                   or lower(coalesce(c.email, '')) like :q escape '\\'
                   or regexp_replace(coalesce(c.phone, '') || ' ' || coalesce(c.whatsapp, ''), '[^0-9]', '', 'g') like :digits
                   or exists (select 1 from quotations q where q.customer_id = c.id and lower(q.folio) like :q escape '\\')
                   or exists (select 1 from orders o where o.customer_id = c.id and lower(o.folio) like :q escape '\\'))
              and (cast(:active as boolean) is null or c.active = :active)
            """,
            nativeQuery = true)
    Page<Customer> search(@Param("q") String q, @Param("digits") String digits, @Param("active") Boolean active, Pageable pageable);

    /** Posibles duplicados por correo, teléfono (sólo dígitos) o nombre completo. */
    @Query(value = """
            select c.* from customers c
            where (cast(:id as bigint) is null or c.id <> :id)
              and ((cast(:email as text) is not null and lower(c.email) = lower(:email))
                or (cast(:phone as text) is not null and length(:phone) >= 7 and
                    (regexp_replace(coalesce(c.phone,''), '[^0-9]', '', 'g') like '%' || :phone
                     or regexp_replace(coalesce(c.whatsapp,''), '[^0-9]', '', 'g') like '%' || :phone))
                or (cast(:name as text) is not null and lower(c.first_name || ' ' || coalesce(c.last_name, '')) = lower(:name)))
            limit 5
            """, nativeQuery = true)
    List<Customer> findPossibleDuplicates(@Param("id") Long id, @Param("email") String email, @Param("phone") String phone,
                                          @Param("name") String name);

    @Query(value = "select exists(select 1 from quotations where customer_id = :id) or exists(select 1 from orders where customer_id = :id)", nativeQuery = true)
    boolean hasOperations(@Param("id") Long id);
}
