package com.barbaro.api.users;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface RoleRepository extends JpaRepository<Role, Long> {

    @Query("select distinct r from Role r left join fetch r.permissions order by r.name")
    List<Role> findAllWithPermissions();

    @Query("select r from Role r left join fetch r.permissions where r.id = :id")
    Optional<Role> findWithPermissions(@Param("id") Long id);

    @Query("select r from Role r where lower(r.name) = lower(:name)")
    Optional<Role> findByNameIgnoreCase(@Param("name") String name);

    @Query("select count(u) from User u join u.roles r where r.id = :roleId")
    long countUsers(@Param("roleId") Long roleId);
}
