package com.barbaro.api.users;

import com.barbaro.api.auth.PasswordPolicy;
import com.barbaro.api.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Set;

/**
 * Inicialización única y segura del primer administrador.
 * Sólo actúa si la tabla de usuarios está VACÍA y existen BOOTSTRAP_ADMIN_EMAIL y
 * BOOTSTRAP_ADMIN_PASSWORD. El usuario creado debe cambiar su contraseña al entrar.
 * Una vez creado, estas variables pueden (y deben) eliminarse del entorno.
 */
@Component
@Order(1)
public class AdminBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final AppProperties props;

    public AdminBootstrap(UserRepository users, RoleRepository roles, PasswordEncoder encoder, AppProperties props) {
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.props = props;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.count() > 0) return;
        var b = props.bootstrap();
        if (b == null || b.adminEmail() == null || b.adminEmail().isBlank() || b.adminPassword() == null || b.adminPassword().isBlank()) {
            if (!props.demo().enabled()) {
                log.warn("No hay usuarios. Define BOOTSTRAP_ADMIN_EMAIL y BOOTSTRAP_ADMIN_PASSWORD para crear el primer administrador.");
            }
            return;
        }
        PasswordPolicy.validate("BOOTSTRAP_ADMIN_PASSWORD", b.adminPassword());
        Role admin = roles.findByNameIgnoreCase("Administrador")
                .orElseThrow(() -> new IllegalStateException("No existe el rol Administrador"));
        User u = new User();
        u.setEmail(b.adminEmail().trim().toLowerCase(Locale.ROOT));
        u.setFullName(b.adminName() == null || b.adminName().isBlank() ? "Administrador" : b.adminName());
        u.setPasswordHash(encoder.encode(b.adminPassword()));
        u.setMustChangePassword(true);
        u.setRoles(Set.of(admin));
        users.save(u);
        log.info("Administrador inicial creado ({}). Elimina BOOTSTRAP_ADMIN_PASSWORD del entorno.", u.getEmail());
    }
}
