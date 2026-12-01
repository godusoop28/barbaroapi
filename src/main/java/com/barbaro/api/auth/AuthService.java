package com.barbaro.api.auth;

import com.barbaro.api.audit.AuditService;
import com.barbaro.api.common.ApiException;
import com.barbaro.api.config.AppProperties;
import com.barbaro.api.security.ClientInfo;
import com.barbaro.api.security.CurrentUser;
import com.barbaro.api.security.JwtAuthenticationFilter;
import com.barbaro.api.security.JwtService;
import com.barbaro.api.security.LoginRateLimiter;
import com.barbaro.api.users.Role;
import com.barbaro.api.users.User;
import com.barbaro.api.users.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.UUID;

import static com.barbaro.api.auth.AuthDtos.*;

@Service
public class AuthService {

    private static final String INVALID_CREDENTIALS = "Correo o contraseña incorrectos.";
    /** Ventana para tolerar refrescos simultáneos desde dos pestañas sin considerarlo robo de token. */
    private static final Duration REFRESH_RACE_GRACE = Duration.ofSeconds(20);

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordResetTokenRepository resetTokens;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final AppProperties props;
    private final LoginRateLimiter rateLimiter;
    private final MailService mail;
    private final AuditService audit;
    private final Clock clock;
    private final String dummyHash;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordResetTokenRepository resetTokens,
                       PasswordEncoder encoder, JwtService jwt, AppProperties props, LoginRateLimiter rateLimiter,
                       MailService mail, AuditService audit, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.resetTokens = resetTokens;
        this.encoder = encoder;
        this.jwt = jwt;
        this.props = props;
        this.rateLimiter = rateLimiter;
        this.mail = mail;
        this.audit = audit;
        this.clock = clock;
        this.dummyHash = encoder.encode("dummy-password-for-timing-0");
    }

    @Transactional(noRollbackFor = ApiException.class)
    public TokenResponse login(LoginRequest req) {
        String ip = ClientInfo.ip();
        if (!rateLimiter.tryAcquire("login:" + ip)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS",
                    "Demasiados intentos. Espera unos minutos e intenta de nuevo.");
        }
        Instant now = clock.instant();
        User user = users.findByEmailIgnoreCase(req.email().trim()).orElse(null);
        if (user == null) {
            encoder.matches(req.password(), dummyHash); // tiempo de respuesta constante
            audit.recordAuth("LOGIN_FAILED", null, req.email().trim(), "Intento de acceso con correo no registrado");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", INVALID_CREDENTIALS);
        }
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_LOCKED",
                    "Tu cuenta está bloqueada temporalmente por varios intentos fallidos. Intenta más tarde o restablece tu contraseña.");
        }
        if (!encoder.matches(req.password(), user.getPasswordHash())) {
            user.setFailedAttempts(user.getFailedAttempts() + 1);
            if (user.getFailedAttempts() >= props.security().maxFailedAttempts()) {
                user.setLockedUntil(now.plus(props.security().lockDuration()));
                user.setFailedAttempts(0);
                audit.recordAuth("ACCOUNT_LOCKED", user.getId(), user.getEmail(), "Cuenta bloqueada temporalmente por intentos fallidos");
            } else {
                audit.recordAuth("LOGIN_FAILED", user.getId(), user.getEmail(), "Contraseña incorrecta");
            }
            users.save(user);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", INVALID_CREDENTIALS);
        }
        if (!user.isActive()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Tu cuenta está desactivada. Contacta a un administrador.");
        }
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        users.save(user);
        audit.recordAuth("LOGIN", user.getId(), user.getEmail(), "Inicio de sesión");
        return issueTokens(user, UUID.randomUUID());
    }

    public boolean quickAccessEnabled() {
        return props.quickAccess() != null && props.quickAccess().active();
    }

    /** Acceso directo temporal: inicia sesión como el usuario configurado sin pedir contraseña. */
    @Transactional
    public TokenResponse quickAccess() {
        if (!quickAccessEnabled()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "El acceso directo no está habilitado.");
        }
        User user = users.findByEmailIgnoreCase(props.quickAccess().email().trim())
                .flatMap(u -> users.findWithPermissions(u.getId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                        "El usuario del acceso directo no existe."));
        if (!user.isActive()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "El usuario del acceso directo está desactivado.");
        }
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(clock.instant());
        users.save(user);
        audit.recordAuth("LOGIN_QUICK_ACCESS", user.getId(), user.getEmail(), "Inicio de sesión por acceso directo");
        return issueTokens(user, UUID.randomUUID());
    }

    @Transactional(noRollbackFor = ApiException.class)
    public TokenResponse refresh(String rawToken) {
        Instant now = clock.instant();
        RefreshToken token = refreshTokens.findForUpdate(TokenGenerator.sha256(rawToken))
                .orElseThrow(AuthService::sessionExpired);
        if (token.getRevokedAt() != null) {
            if (token.getReplacedBy() != null && token.getRevokedAt().isAfter(now.minus(REFRESH_RACE_GRACE))) {
                throw new ApiException(HttpStatus.CONFLICT, "REFRESH_RACE", "La sesión se está actualizando. Reintenta.");
            }
            // Reutilización de un token ya rotado: posible robo. Se revoca toda la familia.
            refreshTokens.revokeFamily(token.getFamilyId(), now);
            audit.recordAuth("REFRESH_REUSE", token.getUserId(), null, "Reutilización de token de sesión detectada; sesiones revocadas");
            throw sessionExpired();
        }
        if (token.getExpiresAt().isBefore(now)) throw sessionExpired();
        User user = users.findWithPermissions(token.getUserId()).filter(User::isActive).orElseThrow(AuthService::sessionExpired);

        TokenResponse response = issueTokens(user, token.getFamilyId());
        RefreshToken replacement = refreshTokens.findForUpdate(TokenGenerator.sha256(response.refreshToken())).orElseThrow();
        token.setRevokedAt(now);
        token.setReplacedBy(replacement.getId());
        return response;
    }

    @Transactional
    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        refreshTokens.findForUpdate(TokenGenerator.sha256(rawToken)).ifPresent(t -> {
            refreshTokens.revokeFamily(t.getFamilyId(), clock.instant());
            audit.recordAuth("LOGOUT", t.getUserId(), null, "Cierre de sesión");
        });
    }

    @Transactional(readOnly = true)
    public MeResponse me() {
        User u = users.findWithPermissions(CurrentUser.get().id()).orElseThrow(AuthService::sessionExpired);
        return toMe(u);
    }

    @Transactional
    public MeResponse updateProfile(UpdateProfileRequest req) {
        User u = users.findWithPermissions(CurrentUser.get().id()).orElseThrow(AuthService::sessionExpired);
        u.setFullName(req.fullName().trim());
        u.setPhone(req.phone() == null || req.phone().isBlank() ? null : req.phone().trim());
        audit.record("PROFILE_UPDATED", "USER", u.getId(), "Actualizó su perfil");
        return toMe(u);
    }

    @Transactional
    public void forgotPassword(ForgotPasswordRequest req) {
        if (!rateLimiter.tryAcquire("forgot:" + ClientInfo.ip())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS", "Demasiadas solicitudes. Espera unos minutos.");
        }
        users.findByEmailIgnoreCase(req.email().trim()).filter(User::isActive).ifPresent(user -> {
            Instant now = clock.instant();
            resetTokens.invalidateAll(user.getId(), now);
            String raw = TokenGenerator.randomToken();
            PasswordResetToken t = new PasswordResetToken();
            t.setUserId(user.getId());
            t.setTokenHash(TokenGenerator.sha256(raw));
            t.setCreatedAt(now);
            t.setExpiresAt(now.plus(props.security().passwordResetExpiration()));
            resetTokens.save(t);
            String link = props.frontendUrl().replaceAll("/$", "") + "/restablecer-contrasena?token=" + URLEncoder.encode(raw, StandardCharsets.UTF_8);
            mail.sendPasswordReset(user.getEmail(), user.getFullName(), link);
            audit.recordAuth("PASSWORD_RESET_REQUESTED", user.getId(), user.getEmail(), "Solicitud de recuperación de contraseña");
        });
        // Respuesta idéntica exista o no el correo (no se revela información).
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest req) {
        PasswordPolicy.validate("newPassword", req.newPassword());
        Instant now = clock.instant();
        PasswordResetToken t = resetTokens.findForUpdate(TokenGenerator.sha256(req.token()))
                .filter(x -> x.getUsedAt() == null && x.getExpiresAt().isAfter(now))
                .orElseThrow(() -> ApiException.business("INVALID_RESET_TOKEN",
                        "El enlace de recuperación no es válido o ya expiró. Solicita uno nuevo."));
        User user = users.findById(t.getUserId()).filter(User::isActive)
                .orElseThrow(() -> ApiException.business("INVALID_RESET_TOKEN", "El enlace de recuperación no es válido."));
        t.setUsedAt(now);
        user.setPasswordHash(encoder.encode(req.newPassword()));
        user.setMustChangePassword(false);
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        user.bumpTokenVersion();
        refreshTokens.revokeAllForUser(user.getId(), now);
        audit.recordAuth("PASSWORD_RESET", user.getId(), user.getEmail(), "Contraseña restablecida mediante enlace");
    }

    @Transactional
    public TokenResponse changePassword(ChangePasswordRequest req) {
        User user = users.findWithPermissions(CurrentUser.get().id()).orElseThrow(AuthService::sessionExpired);
        if (!encoder.matches(req.currentPassword(), user.getPasswordHash())) {
            throw ApiException.field("currentPassword", "La contraseña actual no es correcta.");
        }
        PasswordPolicy.validate("newPassword", req.newPassword());
        if (encoder.matches(req.newPassword(), user.getPasswordHash())) {
            throw ApiException.field("newPassword", "La nueva contraseña debe ser diferente a la actual.");
        }
        user.setPasswordHash(encoder.encode(req.newPassword()));
        user.setMustChangePassword(false);
        user.bumpTokenVersion();
        refreshTokens.revokeAllForUser(user.getId(), clock.instant());
        users.saveAndFlush(user);
        audit.record("PASSWORD_CHANGED", "USER", user.getId(), "Cambió su contraseña");
        return issueTokens(user, UUID.randomUUID());
    }

    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void purgeExpiredTokens() {
        Instant limit = clock.instant().minus(Duration.ofDays(1));
        refreshTokens.deleteExpired(limit);
        resetTokens.deleteExpired(limit);
    }

    private TokenResponse issueTokens(User user, UUID family) {
        Instant now = clock.instant();
        String raw = TokenGenerator.randomToken();
        RefreshToken rt = new RefreshToken();
        rt.setUserId(user.getId());
        rt.setTokenHash(TokenGenerator.sha256(raw));
        rt.setFamilyId(family);
        rt.setCreatedAt(now);
        rt.setExpiresAt(now.plus(props.jwt().refreshExpiration()));
        rt.setIpAddress(ClientInfo.ip());
        rt.setUserAgent(ClientInfo.userAgent());
        refreshTokens.saveAndFlush(rt);
        String access = jwt.issueAccessToken(user.getId(), user.getEmail(), user.getTokenVersion());
        return new TokenResponse(access, jwt.accessExpirationSeconds(), raw, props.jwt().refreshExpiration().toSeconds(), toMe(user));
    }

    public static MeResponse toMe(User u) {
        var principal = JwtAuthenticationFilter.toPrincipal(u);
        var roles = u.getRoles().stream().sorted(Comparator.comparing(Role::getName)).map(Role::getName).toList();
        return new MeResponse(u.getId(), u.getEmail(), u.getFullName(), u.getPhone(), roles, principal.permissions(), u.isMustChangePassword());
    }

    private static ApiException sessionExpired() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_EXPIRED", "Tu sesión expiró. Inicia sesión de nuevo.");
    }
}
