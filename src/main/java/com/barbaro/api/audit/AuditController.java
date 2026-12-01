package com.barbaro.api.audit;

import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/audit")
@Tag(name = "Auditoría")
public class AuditController {
    private final AuditLogRepository repo;

    public AuditController(AuditLogRepository repo) {
        this.repo = repo;
    }

    public record AuditDto(Long id, Long userId, String userEmail, String action, String entityType, String entityId,
                           String description, String beforeData, String afterData, Instant createdAt) {}

    @GetMapping
    @PreAuthorize("hasAuthority('AUDIT_VIEW')")
    @Transactional(readOnly = true)
    @Operation(summary = "Consultar bitácora de operaciones")
    public PageResponse<AuditDto> list(@RequestParam(required = false) String entityType,
                                       @RequestParam(required = false) String entityId,
                                       @RequestParam(required = false) Long userId,
                                       @RequestParam(required = false) String action,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                       @RequestParam(required = false) Integer page,
                                       @RequestParam(required = false) Integer size) {
        ZoneId mx = ZoneId.of("America/Mexico_City");
        Instant f = from == null ? null : from.atStartOfDay(mx).toInstant();
        Instant t = to == null ? null : to.plusDays(1).atStartOfDay(mx).toInstant();
        var pageable = Pagination.of(page, size, "createdAt,desc", Set.of("createdAt"), "createdAt,desc");
        return PageResponse.of(repo.search(entityType, entityId, userId, action, f, t, pageable),
                a -> new AuditDto(a.getId(), a.getUserId(), a.getUserEmail(), a.getAction(), a.getEntityType(),
                        a.getEntityId(), a.getDescription(), a.getBeforeData(), a.getAfterData(), a.getCreatedAt()));
    }
}
