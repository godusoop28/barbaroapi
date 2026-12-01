package com.barbaro.api.users;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.Set;

public final class UserDtos {
    private UserDtos() {}

    public record RoleRef(Long id, String name) {}

    public record UserDto(Long id, String email, String fullName, String phone, boolean active, List<RoleRef> roles,
                          Instant lastLoginAt, boolean locked, boolean mustChangePassword, Instant createdAt, Long version) {}

    public record CreateUserRequest(
            @NotBlank(message = "Escribe el correo.") @Email(message = "Correo no válido.") @Size(max = 180) String email,
            @NotBlank(message = "Escribe el nombre.") @Size(max = 150) String fullName,
            @Size(max = 40) String phone,
            @NotBlank(message = "Escribe una contraseña temporal.") String password,
            @NotEmpty(message = "Asigna al menos un rol.") Set<Long> roleIds,
            boolean mustChangePassword) {}

    public record UpdateUserRequest(
            @Email(message = "Correo no válido.") @Size(max = 180) String email,
            @Size(max = 150) String fullName,
            @Size(max = 40) String phone,
            Set<Long> roleIds,
            String newPassword,
            Boolean unlock,
            Long version) {}

    public record StatusRequest(@NotNull Boolean active) {}

    public record PermissionDto(String code, String name, String module, String description) {}

    public record RoleDto(Long id, String name, String description, boolean systemRole, Set<String> permissions,
                          long userCount, Long version) {}

    public record RoleRequest(@NotBlank(message = "Escribe el nombre del rol.") @Size(max = 80) String name,
                              @Size(max = 300) String description,
                              @NotNull Set<String> permissions,
                              Long version) {}
}
