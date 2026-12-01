package com.barbaro.api.files;

import com.barbaro.api.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

@Configuration
public class StorageConfig {
    private static final Logger log = LoggerFactory.getLogger(StorageConfig.class);

    @Bean
    public FileStorage fileStorage(AppProperties props, Environment env) {
        String provider = props.storage().provider() == null ? "local" : props.storage().provider().toLowerCase();
        boolean prod = env.acceptsProfiles(Profiles.of("prod"));
        if ("cloudinary".equals(provider) || prod) {
            if (props.cloudinary().configured()) return new CloudinaryFileStorage(props);
            if (prod) {
                // Render no tiene disco persistente: nunca se usa almacenamiento local en producción.
                log.warn("Cloudinary no está configurado: la carga de archivos estará deshabilitada hasta definir CLOUDINARY_*.");
                return new UnconfiguredStorage();
            }
            throw new IllegalStateException("STORAGE_PROVIDER=cloudinary requiere CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY y CLOUDINARY_API_SECRET.");
        }
        return new LocalFileStorage(props);
    }
}
