package com.barbaro.api.auth;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import static com.barbaro.api.auth.AuthDtos.*;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Autenticación")
public class AuthController {
    private final AuthService service;

    public AuthController(AuthService service) {
        this.service = service;
    }

    @PostMapping("/login")
    @Operation(summary = "Iniciar sesión con correo y contraseña")
    public TokenResponse login(@Valid @RequestBody LoginRequest req) {
        return service.login(req);
    }

    @GetMapping("/quick-access")
    @Operation(summary = "Indica si el acceso directo temporal está habilitado")
    public java.util.Map<String, Boolean> quickAccessStatus() {
        return java.util.Map.of("enabled", service.quickAccessEnabled());
    }

    @PostMapping("/quick-access")
    @Operation(summary = "Acceso directo temporal sin contraseña (sólo si QUICK_ACCESS_ENABLED=true)")
    public TokenResponse quickAccess() {
        return service.quickAccess();
    }

    @PostMapping("/refresh")
    @Operation(summary = "Renovar la sesión (rota el token de renovación)")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest req) {
        return service.refresh(req.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Cerrar sesión (revoca el token de renovación)")
    public void logout(@RequestBody(required = false) LogoutRequest req) {
        service.logout(req == null ? null : req.refreshToken());
    }

    @GetMapping("/me")
    @Operation(summary = "Usuario autenticado y sus permisos")
    public MeResponse me() {
        return service.me();
    }

    @PatchMapping("/me")
    @Operation(summary = "Actualizar perfil propio")
    public MeResponse updateProfile(@Valid @RequestBody UpdateProfileRequest req) {
        return service.updateProfile(req);
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Solicitar enlace de recuperación (respuesta idéntica exista o no el correo)")
    public void forgot(@Valid @RequestBody ForgotPasswordRequest req) {
        service.forgotPassword(req);
    }

    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Restablecer contraseña con token de un solo uso")
    public void reset(@Valid @RequestBody ResetPasswordRequest req) {
        service.resetPassword(req);
    }

    @PostMapping("/change-password")
    @Operation(summary = "Cambiar contraseña propia (devuelve una nueva sesión)")
    public TokenResponse change(@Valid @RequestBody ChangePasswordRequest req) {
        return service.changePassword(req);
    }
}
