package com.barbaro.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication(exclude = org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
@EnableScheduling
public class BarbaroApiApplication {

    public static void main(String[] args) {
        // Todas las marcas de tiempo se manejan en UTC; la zona comercial (America/Mexico_City)
        // se aplica explícitamente al calcular fechas de negocio.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(BarbaroApiApplication.class, args);
    }
}
