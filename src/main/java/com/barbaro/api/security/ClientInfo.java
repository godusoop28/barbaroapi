package com.barbaro.api.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** IP del cliente. La capa de Next.js reenvía la IP original en X-Forwarded-For. */
public final class ClientInfo {
    private ClientInfo() {}

    public static String ip() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes sra) return ip(sra.getRequest());
        return null;
    }

    public static String ip(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) {
            String first = fwd.split(",")[0].trim();
            return first.length() > 64 ? first.substring(0, 64) : first;
        }
        return req.getRemoteAddr();
    }

    public static String userAgent() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes sra) {
            String ua = sra.getRequest().getHeader("User-Agent");
            if (ua != null && ua.length() > 300) ua = ua.substring(0, 300);
            return ua;
        }
        return null;
    }
}
