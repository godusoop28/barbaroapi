package com.barbaro.api.security;

import com.barbaro.api.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

/** Emisión y validación de JWT de acceso (HS256, corta duración). */
@Service
public class JwtService {

    private final SecretKey key;
    private final AppProperties props;
    private final Clock clock;

    public record TokenClaims(Long userId, int tokenVersion) {}

    public JwtService(AppProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
        String secret = props.jwt().secret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET es obligatorio y debe tener al menos 32 bytes.");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String issueAccessToken(Long userId, String email, int tokenVersion) {
        Instant now = clock.instant();
        return Jwts.builder()
                .issuer(props.jwt().issuer())
                .subject(String.valueOf(userId))
                .claim("email", email)
                .claim("tv", tokenVersion)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(props.jwt().accessExpiration())))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    public long accessExpirationSeconds() {
        return props.jwt().accessExpiration().toSeconds();
    }

    public Optional<TokenClaims> parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(props.jwt().issuer())
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            Number tv = claims.get("tv", Number.class);
            return Optional.of(new TokenClaims(Long.valueOf(claims.getSubject()), tv == null ? -1 : tv.intValue()));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
