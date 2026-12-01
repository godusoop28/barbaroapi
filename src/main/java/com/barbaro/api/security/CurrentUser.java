package com.barbaro.api.security;

import com.barbaro.api.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/** Acceso al usuario autenticado desde la capa de servicios. */
public final class CurrentUser {
    private CurrentUser() {}

    public static Optional<AuthUser> optional() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthUser u) return Optional.of(u);
        return Optional.empty();
    }

    public static AuthUser get() {
        return optional().orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Tu sesión expiró. Inicia sesión de nuevo."));
    }

    public static Long id() {
        return optional().map(AuthUser::id).orElse(null);
    }

    public static boolean has(String permission) {
        return optional().map(u -> u.has(permission)).orElse(false);
    }

    /** Verificación de permiso en la capa de servicios (además de @PreAuthorize en controladores). */
    public static void require(String permission) {
        if (!has(permission)) throw ApiException.forbidden("No tienes permiso para realizar esta acción.");
    }
}
