package com.barbaro.api.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    @Query("""
            select a from AuditLog a
            where (:entityType is null or a.entityType = :entityType)
              and (:entityId is null or a.entityId = :entityId)
              and (:userId is null or a.userId = :userId)
              and (:action is null or a.action = :action)
              and (cast(:from as timestamp) is null or a.createdAt >= :from)
              and (cast(:to as timestamp) is null or a.createdAt < :to)
            """)
    Page<AuditLog> search(@Param("entityType") String entityType, @Param("entityId") String entityId,
                          @Param("userId") Long userId, @Param("action") String action,
                          @Param("from") Instant from, @Param("to") Instant to, Pageable pageable);

    List<AuditLog> findTop15ByActionInOrderByCreatedAtDesc(Collection<String> actions);

    List<AuditLog> findByEntityTypeAndEntityIdOrderByCreatedAtDesc(String entityType, String entityId);
}
