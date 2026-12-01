package com.barbaro.api.support;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base de pruebas de integración contra PostgreSQL real.
 * <ul>
 *   <li>Si hay Docker disponible se usa Testcontainers (postgres:16-alpine).</li>
 *   <li>Si no, se usa la base indicada en TEST_DB_URL / TEST_DB_USER / TEST_DB_PASSWORD
 *       (por defecto jdbc:postgresql://localhost:5433/barbaro_test). La base se limpia antes de cada prueba.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTest {

    static PostgreSQLContainer<?> container;

    static {
        boolean docker;
        try {
            docker = DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable t) {
            docker = false;
        }
        if (docker && System.getenv("TEST_DB_URL") == null) {
            container = new PostgreSQLContainer<>("postgres:16-alpine");
            container.start();
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry r) {
        if (container != null) {
            r.add("spring.datasource.url", container::getJdbcUrl);
            r.add("spring.datasource.username", container::getUsername);
            r.add("spring.datasource.password", container::getPassword);
        } else {
            r.add("spring.datasource.url", () -> env("TEST_DB_URL", "jdbc:postgresql://localhost:5433/barbaro_test"));
            r.add("spring.datasource.username", () -> env("TEST_DB_USER", "barbaro"));
            r.add("spring.datasource.password", () -> env("TEST_DB_PASSWORD", "barbaro"));
        }
    }

    @Autowired
    protected Flyway flyway;

    @Autowired
    protected TestData data;

    @Autowired
    protected com.barbaro.api.security.LoginRateLimiter rateLimiter;

    @BeforeEach
    void resetDatabase() {
        flyway.clean();
        flyway.migrate();
        rateLimiter.clear();
        data.reset();
    }

    private static String env(String k, String def) {
        String v = System.getenv(k);
        return v == null || v.isBlank() ? def : v;
    }
}
