package com.barbaro.api.users;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    @Query("select u from User u where lower(u.email) = lower(:email)")
    Optional<User> findByEmailIgnoreCase(@Param("email") String email);

    @Query("select distinct u from User u left join fetch u.roles r left join fetch r.permissions where u.id = :id")
    Optional<User> findWithPermissions(@Param("id") Long id);

    @EntityGraph(attributePaths = "roles")
    @Query("""
            select u from User u
            where (:q is null or lower(u.fullName) like :q escape '\\' or lower(u.email) like :q escape '\\')
              and (:active is null or u.active = :active)
            """)
    Page<User> search(@Param("q") String q, @Param("active") Boolean active, Pageable pageable);

    /** Administradores activos = usuarios activos con un rol que puede administrar roles y permisos. */
    @Query(value = """
            select count(distinct u.id) from users u
              join user_roles ur on ur.user_id = u.id
              join role_permissions rp on rp.role_id = ur.role_id
            where u.active and rp.permission_code = 'ROLES_MANAGE'
            """, nativeQuery = true)
    long countActiveAdministrators();
}
