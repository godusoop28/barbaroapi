package com.barbaro.api.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String timezone,
        String frontendUrl,
        String allowedOrigins,
        Jwt jwt,
        Security security,
        Mail mail,
        Storage storage,
        Cloudinary cloudinary,
        Bootstrap bootstrap,
        Demo demo,
        Imports imports,
        QuickAccess quickAccess
) {
    public record Jwt(String secret, String issuer, Duration accessExpiration, Duration refreshExpiration) {}

    public record Security(int maxFailedAttempts, Duration lockDuration, Duration passwordResetExpiration) {}

    public record Mail(String from, boolean enabled, boolean logLinks) {}

    public record Storage(String provider, String localPath, long maxImageBytes, long maxDocumentBytes) {}

    public record Cloudinary(String cloudName, String apiKey, String apiSecret, String folder) {
        public boolean configured() {
            return notBlank(cloudName) && notBlank(apiKey) && notBlank(apiSecret);
        }
    }

    public record Bootstrap(String adminEmail, String adminPassword, String adminName) {}

    public record Demo(boolean enabled) {}

    public record Imports(int maxRows) {}

    /** Acceso directo temporal sin contraseña (sólo revisión/demostración). */
    public record QuickAccess(boolean enabled, String email) {
        public boolean active() {
            return enabled && notBlank(email);
        }
    }

    public List<String> allowedOriginList() {
        if (allowedOrigins == null || allowedOrigins.isBlank()) return List.of();
        return Arrays.stream(allowedOrigins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
