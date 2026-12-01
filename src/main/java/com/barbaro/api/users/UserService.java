package com.barbaro.api.users;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.auth.PasswordPolicy;
import com.barbaro.api.auth.RefreshTokenRepository;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.common.Codes;
import com.barbaro.api.common.PageResponse;
import com.barbaro.api.common.Pagination;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.Perms;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

import static com.barbaro.api.users.UserDtos.*;

@Service
public class UserService {

    private final UserRepository users;
    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;
    private final AuditService audit;

    public UserService(UserRepository users, RoleRepository roles, PermissionRepository permissions,
                       RefreshTokenRepository refreshTokens, PasswordEncoder encoder, AuditService audit) {
        this.users = users;
        this.roles = roles;
        this.permissions = permissions;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ usuarios

    @Transactional(readOnly = true)
    public PageResponse<UserDto> list(String q, Boolean active, Integer page, Integer size, String sort) {
        var pageable = Pagination.of(page, size, sort, Set.of("fullName", "email", "createdAt", "lastLoginAt"), "fullName,asc");
        return PageResponse.of(users.search(Codes.like(q), active, pageable), UserService::toDto);
    }

    @Transactional(readOnly = true)
    public UserDto get(Long id) {
        return toDto(find(id));
    }

    @Transactional
    public UserDto create(CreateUserRequest req) {
        PasswordPolicy.validate("password", req.password());
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (users.findByEmailIgnoreCase(email).isPresent()) throw ApiException.field("email", "Ya existe un usuario con ese correo.");
        User u = new User();
        u.setEmail(email);
        u.setFullName(req.fullName().trim());
        u.setPhone(Codes.blankToNull(req.phone()));
        u.setPasswordHash(encoder.encode(req.password()));
        u.setMustChangePassword(req.mustChangePassword());
        u.setRoles(loadRoles(req.roleIds()));
        users.save(u);
        audit.record("USER_CREATED", "USER", u.getId(), "Creó el usuario " + email,
                null, Map.of("email", email, "roles", roleNames(u)));
        return toDto(u);
    }

    @Transactional
    public UserDto update(Long id, UpdateUserRequest req) {
        User u = find(id);
        checkVersion(u.getVersion(), req.version());
        Map<String, Object> before = Map.of("email", u.getEmail(), "fullName", u.getFullName(), "roles", roleNames(u));
        boolean invalidate = false;
        if (req.email() != null && !req.email().equalsIgnoreCase(u.getEmail())) {
            String email = req.email().trim().toLowerCase(Locale.ROOT);
            users.findByEmailIgnoreCase(email).filter(o -> !o.getId().equals(id))
                    .ifPresent(o -> { throw ApiException.field("email", "Ya existe un usuario con ese correo."); });
            u.setEmail(email);
        }
        if (req.fullName() != null && !req.fullName().isBlank()) u.setFullName(req.fullName().trim());
        if (req.phone() != null) u.setPhone(Codes.blankToNull(req.phone()));
        if (req.roleIds() != null) {
            CurrentUser.require(Perms.ROLES_MANAGE);
            if (req.roleIds().isEmpty()) throw ApiException.field("roleIds", "Asigna al menos un rol.");
            u.setRoles(loadRoles(req.roleIds()));
            invalidate = true;
        }
        if (req.newPassword() != null && !req.newPassword().isBlank()) {
            PasswordPolicy.validate("newPassword", req.newPassword());
            u.setPasswordHash(encoder.encode(req.newPassword()));
            u.setMustChangePassword(true);
            invalidate = true;
        }
        if (Boolean.TRUE.equals(req.unlock())) {
            u.setLockedUntil(null);
            u.setFailedAttempts(0);
        }
        if (invalidate) {
            u.bumpTokenVersion();
            refreshTokens.revokeAllForUser(u.getId(), Instant.now());
        }
        users.saveAndFlush(u);
        ensureAnAdministratorRemains();
        audit.record("USER_UPDATED", "USER", u.getId(), "Modificó el usuario " + u.getEmail(), before,
                Map.of("email", u.getEmail(), "fullName", u.getFullName(), "roles", roleNames(u)));
        return toDto(u);
    }

    @Transactional
    public UserDto setStatus(Long id, boolean active) {
        User u = find(id);
        if (!active && u.getId().equals(CurrentUser.id())) {
            throw ApiException.business("No puedes desactivar tu propia cuenta.");
        }
        u.setActive(active);
        if (!active) {
            // Invalida sesiones abiertas de inmediato
            u.bumpTokenVersion();
            refreshTokens.revokeAllForUser(u.getId(), Instant.now());
        }
        users.saveAndFlush(u);
        ensureAnAdministratorRemains();
        audit.record(active ? "USER_ENABLED" : "USER_DISABLED", "USER", u.getId(),
                (active ? "Reactivó" : "Desactivó") + " al usuario " + u.getEmail());
        return toDto(u);
    }

    // ------------------------------------------------------------------ roles

    @Transactional(readOnly = true)
    public List<RoleDto> listRoles() {
        return roles.findAllWithPermissions().stream().map(this::toRoleDto).toList();
    }

    @Transactional(readOnly = true)
    public RoleDto getRole(Long id) {
        return toRoleDto(roles.findWithPermissions(id).orElseThrow(() -> ApiException.notFound("El rol")));
    }

    @Transactional(readOnly = true)
    public List<PermissionDto> listPermissions() {
        return permissions.findAllByOrderBySortOrderAsc().stream()
                .map(p -> new PermissionDto(p.getCode(), p.getName(), p.getModule(), p.getDescription())).toList();
    }

    @Transactional
    public RoleDto createRole(RoleRequest req) {
        roles.findByNameIgnoreCase(req.name().trim()).ifPresent(r -> { throw ApiException.field("name", "Ya existe un rol con ese nombre."); });
        Role r = new Role();
        r.setName(req.name().trim());
        r.setDescription(Codes.blankToNull(req.description()));
        r.setPermissions(validPermissions(req.permissions()));
        roles.save(r);
        audit.record("ROLE_CREATED", "ROLE", r.getId(), "Creó el rol " + r.getName(), null, new TreeSet<>(r.getPermissions()));
        return toRoleDto(r);
    }

    @Transactional
    public RoleDto updateRole(Long id, RoleRequest req) {
        Role r = roles.findWithPermissions(id).orElseThrow(() -> ApiException.notFound("El rol"));
        checkVersion(r.getVersion(), req.version());
        Set<String> before = new TreeSet<>(r.getPermissions());
        roles.findByNameIgnoreCase(req.name().trim()).filter(o -> !o.getId().equals(id))
                .ifPresent(o -> { throw ApiException.field("name", "Ya existe un rol con ese nombre."); });
        r.setName(req.name().trim());
        r.setDescription(Codes.blankToNull(req.description()));
        r.getPermissions().clear();
        r.getPermissions().addAll(validPermissions(req.permissions()));
        roles.saveAndFlush(r);
        ensureAnAdministratorRemains();
        audit.record("ROLE_PERMISSIONS_CHANGED", "ROLE", r.getId(), "Modificó permisos del rol " + r.getName(),
                before, new TreeSet<>(r.getPermissions()));
        return toRoleDto(r);
    }

    // ------------------------------------------------------------------ apoyo

    /** Impide quedarse sin ningún administrador activo (alguien capaz de administrar roles). */
    private void ensureAnAdministratorRemains() {
        if (users.countActiveAdministrators() == 0) {
            throw ApiException.business("LAST_ADMIN",
                    "No es posible: debe existir al menos un administrador activo con permiso para administrar roles.");
        }
    }

    private Set<String> validPermissions(Set<String> codes) {
        Set<String> valid = new HashSet<>();
        for (Permission p : permissions.findAllById(codes)) valid.add(p.getCode());
        if (valid.size() != codes.size()) throw ApiException.field("permissions", "Hay permisos no reconocidos.");
        return valid;
    }

    private Set<Role> loadRoles(Set<Long> ids) {
        List<Role> found = roles.findAllById(ids);
        if (found.size() != ids.size()) throw ApiException.field("roleIds", "Alguno de los roles no existe.");
        return new HashSet<>(found);
    }

    private User find(Long id) {
        return users.findWithPermissions(id).orElseThrow(() -> ApiException.notFound("El usuario"));
    }

    private static void checkVersion(Long current, Long expected) {
        if (expected != null && !expected.equals(current)) {
            throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Object.class, expected);
        }
    }

    private static List<String> roleNames(User u) {
        return u.getRoles().stream().map(Role::getName).sorted().toList();
    }

    private RoleDto toRoleDto(Role r) {
        return new RoleDto(r.getId(), r.getName(), r.getDescription(), r.isSystemRole(), new TreeSet<>(r.getPermissions()),
                r.getId() == null ? 0 : roles.countUsers(r.getId()), r.getVersion());
    }

    static UserDto toDto(User u) {
        List<RoleRef> rs = u.getRoles().stream().sorted(Comparator.comparing(Role::getName))
                .map(r -> new RoleRef(r.getId(), r.getName())).toList();
        boolean locked = u.getLockedUntil() != null && u.getLockedUntil().isAfter(Instant.now());
        return new UserDto(u.getId(), u.getEmail(), u.getFullName(), u.getPhone(), u.isActive(), rs, u.getLastLoginAt(),
                locked, u.isMustChangePassword(), u.getCreatedAt(), u.getVersion());
    }
}
