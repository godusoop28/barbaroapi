package com.barbaro.api.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Set;

public final class AuthDtos {
    private AuthDtos() {}

    public record LoginRequest(@NotBlank(message = "Escribe tu correo.") @Email(message = "Correo no válido.") String email,
                               @NotBlank(message = "Escribe tu contraseña.") @Size(max = 100) String password) {}

    public record RefreshRequest(@NotBlank String refreshToken) {}

    public record LogoutRequest(String refreshToken) {}

    public record ForgotPasswordRequest(@NotBlank(message = "Escribe tu correo.") @Email(message = "Correo no válido.") String email) {}

    public record ResetPasswordRequest(@NotBlank String token, @NotBlank String newPassword) {}

    public record ChangePasswordRequest(@NotBlank(message = "Escribe tu contraseña actual.") String currentPassword,
                                        @NotBlank(message = "Escribe la nueva contraseña.") String newPassword) {}

    public record MeResponse(Long id, String email, String fullName, String phone, List<String> roles,
                             Set<String> permissions, boolean mustChangePassword) {}

    public record TokenResponse(String accessToken, long accessExpiresIn, String refreshToken, long refreshExpiresIn,
                                MeResponse user) {}

    public record UpdateProfileRequest(@NotBlank(message = "Escribe tu nombre.") @Size(max = 150) String fullName,
                                       @Size(max = 40) String phone) {}
}
