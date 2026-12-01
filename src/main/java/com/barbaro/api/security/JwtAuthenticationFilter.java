package com.barbaro.api.security;

import com.barbaro.api.users.User;
import com.barbaro.api.users.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/**
 * Valida el JWT de acceso y carga al usuario desde la base de datos en cada solicitud,
 * de modo que desactivar un usuario o cambiar sus permisos tiene efecto inmediato
 * (se compara también la versión de token del usuario).
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserRepository users;
    private final TransactionTemplate tx;

    public JwtAuthenticationFilter(JwtService jwtService, UserRepository users, TransactionTemplate tx) {
        this.jwtService = jwtService;
        this.users = users;
        this.tx = tx;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            jwtService.parse(token).ifPresent(claims -> {
                AuthUser principal = tx.execute(status -> users.findWithPermissions(claims.userId())
                        .filter(User::isActive)
                        .filter(u -> u.getTokenVersion() == claims.tokenVersion())
                        .map(JwtAuthenticationFilter::toPrincipal)
                        .orElse(null));
                if (principal != null) {
                    var authorities = principal.permissions().stream().map(SimpleGrantedAuthority::new).toList();
                    var auth = new UsernamePasswordAuthenticationToken(principal, null, authorities);
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            });
        }
        chain.doFilter(request, response);
    }

    public static AuthUser toPrincipal(User u) {
        Set<String> perms = new HashSet<>();
        u.getRoles().forEach(r -> perms.addAll(r.getPermissions()));
        return new AuthUser(u.getId(), u.getEmail(), u.getFullName(), Set.copyOf(perms));
    }
}
