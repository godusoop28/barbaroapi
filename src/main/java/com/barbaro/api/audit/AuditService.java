package com.barbaro.api.audit;

import com.barbaro.api.security.ClientInfo;
import com.barbaro.api.security.CurrentUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Bitácora de operaciones relevantes. Se registra en la misma transacción de la operación
 * (si la operación falla, no queda registro). Nunca registrar contraseñas, tokens ni secretos.
 */
@Service
public class AuditService {
    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private final AuditLogRepository repo;
    private final ObjectMapper mapper;

    public AuditService(AuditLogRepository repo, ObjectMapper mapper) {
        this.repo = repo;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String action, String entityType, Object entityId, String description) {
        record(action, entityType, entityId, description, null, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String action, String entityType, Object entityId, String description, Object before, Object after) {
        AuditLog a = new AuditLog();
        CurrentUser.optional().ifPresent(u -> {
            a.setUserId(u.id());
            a.setUserEmail(u.email());
        });
        a.setAction(action);
        a.setEntityType(entityType);
        a.setEntityId(entityId == null ? null : String.valueOf(entityId));
        a.setDescription(description.length() > 1000 ? description.substring(0, 1000) : description);
        a.setBeforeData(toJson(before));
        a.setAfterData(toJson(after));
        a.setIpAddress(ClientInfo.ip());
        a.setCreatedAt(Instant.now());
        repo.save(a);
    }

    /** Para eventos de autenticación donde no hay usuario en contexto. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordAuth(String action, Long userId, String email, String description) {
        AuditLog a = new AuditLog();
        a.setUserId(userId);
        a.setUserEmail(email);
        a.setAction(action);
        a.setEntityType("USER");
        a.setEntityId(userId == null ? null : String.valueOf(userId));
        a.setDescription(description);
        a.setIpAddress(ClientInfo.ip());
        a.setCreatedAt(Instant.now());
        repo.save(a);
    }

    private String toJson(Object o) {
        if (o == null) return null;
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            log.warn("No se pudo serializar datos de auditoría: {}", e.getMessage());
            return null;
        }
    }
}
