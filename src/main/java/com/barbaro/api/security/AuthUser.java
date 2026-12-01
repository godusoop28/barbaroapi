package com.barbaro.api.security;

import java.util.Set;

/** Principal autenticado (sin contraseña). */
public record AuthUser(Long id, String email, String fullName, Set<String> permissions) {
    public boolean has(String permission) {
        return permissions.contains(permission);
    }
}
