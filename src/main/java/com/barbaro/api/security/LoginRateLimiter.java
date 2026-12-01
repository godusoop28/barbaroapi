package com.barbaro.api.security;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Límite de intentos por dirección IP (ventana deslizante en memoria).
 * Complementa el bloqueo temporal por cuenta (users.failed_attempts / locked_until).
 * Suficiente para una sola instancia; si se escala horizontalmente, el bloqueo por
 * cuenta (persistido en PostgreSQL) sigue protegiendo.
 */
@Component
public class LoginRateLimiter {
    private static final int MAX_PER_WINDOW = 20;
    private static final Duration WINDOW = Duration.ofMinutes(10);

    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public boolean tryAcquire(String key) {
        Instant now = clock.instant();
        Deque<Instant> q = attempts.computeIfAbsent(key == null ? "?" : key, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst().isBefore(now.minus(WINDOW))) q.pollFirst();
            if (q.size() >= MAX_PER_WINDOW) return false;
            q.addLast(now);
            return true;
        }
    }

    public void clear() {
        attempts.clear();
    }

    public void reset(String key) {
        if (key != null) attempts.remove(key);
    }
}
