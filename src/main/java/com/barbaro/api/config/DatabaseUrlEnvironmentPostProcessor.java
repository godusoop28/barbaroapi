package com.barbaro.api.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Convierte de forma segura una URL de conexión estilo Render/Heroku
 * ({@code postgres://usuario:clave@host:puerto/base?sslmode=require}) en las propiedades
 * JDBC que Spring Boot necesita. Sólo se activa cuando existe {@code DATABASE_URL} y
 * NO se definió {@code JDBC_DATABASE_URL} ni {@code DB_HOST}.
 * <p>
 * Una URL {@code postgres://} NO es una URL JDBC válida; por eso se descompone y las
 * credenciales se pasan como usuario/contraseña, nunca incrustadas en la URL JDBC.
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication application) {
        String databaseUrl = env.getProperty("DATABASE_URL");
        if (databaseUrl == null || databaseUrl.isBlank()) return;
        if (env.getProperty("JDBC_DATABASE_URL") != null || env.getProperty("DB_HOST") != null) return;
        Map<String, Object> props = convert(databaseUrl);
        env.getPropertySources().addFirst(new MapPropertySource("renderDatabaseUrl", props));
    }

    static Map<String, Object> convert(String databaseUrl) {
        URI uri = URI.create(databaseUrl.trim());
        String scheme = uri.getScheme();
        if (!"postgres".equals(scheme) && !"postgresql".equals(scheme)) {
            throw new IllegalStateException("DATABASE_URL debe iniciar con postgres:// o postgresql://");
        }
        int port = uri.getPort() > 0 ? uri.getPort() : 5432;
        String path = uri.getPath() == null ? "" : uri.getPath();
        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(uri.getHost()).append(':').append(port).append(path);
        if (uri.getQuery() != null && !uri.getQuery().isBlank()) jdbc.append('?').append(uri.getQuery());
        Map<String, Object> props = new HashMap<>();
        props.put("spring.datasource.url", jdbc.toString());
        String userInfo = uri.getRawUserInfo();
        if (userInfo != null) {
            int idx = userInfo.indexOf(':');
            String user = idx >= 0 ? userInfo.substring(0, idx) : userInfo;
            props.put("spring.datasource.username", URLDecoder.decode(user, StandardCharsets.UTF_8));
            if (idx >= 0) {
                props.put("spring.datasource.password", URLDecoder.decode(userInfo.substring(idx + 1), StandardCharsets.UTF_8));
            }
        }
        return props;
    }
}
