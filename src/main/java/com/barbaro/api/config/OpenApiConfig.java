package com.barbaro.api.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI barbaroOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Barbaro Interiorismo — API administrativa")
                        .version("v1")
                        .description("API REST del sistema administrativo interno. Todas las rutas están bajo /api/v1."))
                .components(new Components().addSecuritySchemes("bearer",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearer"));
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
