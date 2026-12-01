package com.barbaro.api.users;

import com.barbaro.api.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.barbaro.api.users.UserDtos.*;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Usuarios y roles")
public class UserController {
    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @GetMapping("/users")
    @PreAuthorize("hasAuthority('USERS_VIEW')")
    @Operation(summary = "Listar usuarios")
    public PageResponse<UserDto> list(@RequestParam(required = false) String q, @RequestParam(required = false) Boolean active,
                                      @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                      @RequestParam(required = false) String sort) {
        return service.list(q, active, page, size, sort);
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('USERS_CREATE')")
    @Operation(summary = "Crear usuario (sólo administradores autorizados)")
    public UserDto create(@Valid @RequestBody CreateUserRequest req) {
        return service.create(req);
    }

    @GetMapping("/users/{id}")
    @PreAuthorize("hasAuthority('USERS_VIEW')")
    public UserDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PatchMapping("/users/{id}")
    @PreAuthorize("hasAuthority('USERS_UPDATE')")
    @Operation(summary = "Editar usuario; cambiar roles requiere además ROLES_MANAGE")
    public UserDto update(@PathVariable Long id, @Valid @RequestBody UpdateUserRequest req) {
        return service.update(id, req);
    }

    @PatchMapping("/users/{id}/status")
    @PreAuthorize("hasAuthority('USERS_DISABLE')")
    @Operation(summary = "Activar o desactivar usuario (revoca sus sesiones)")
    public UserDto status(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        return service.setStatus(id, req.active());
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAnyAuthority('ROLES_MANAGE','USERS_VIEW')")
    public List<RoleDto> roles() {
        return service.listRoles();
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ROLES_MANAGE')")
    public RoleDto createRole(@Valid @RequestBody RoleRequest req) {
        return service.createRole(req);
    }

    @GetMapping("/roles/{id}")
    @PreAuthorize("hasAnyAuthority('ROLES_MANAGE','USERS_VIEW')")
    public RoleDto role(@PathVariable Long id) {
        return service.getRole(id);
    }

    @PatchMapping("/roles/{id}")
    @PreAuthorize("hasAuthority('ROLES_MANAGE')")
    public RoleDto updateRole(@PathVariable Long id, @Valid @RequestBody RoleRequest req) {
        return service.updateRole(id, req);
    }

    @GetMapping("/permissions")
    @PreAuthorize("hasAnyAuthority('ROLES_MANAGE','USERS_VIEW')")
    public List<PermissionDto> permissions() {
        return service.listPermissions();
    }
}
