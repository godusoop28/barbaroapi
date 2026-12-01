package com.barbaro.api.files;

import com.barbaro.api.config.AppProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

@Configuration
public class StorageConfig {

    @Bean
    public FileStorage fileStorage(AppProperties props, Environment env) {
        String provider = props.storage().provider() == null ? "local" : props.storage().provider().toLowerCase();
        boolean prod = env.acceptsProfiles(Profiles.of("prod"));
        if ("cloudinary".equals(provider)) {
            if (!props.cloudinary().configured()) {
                throw new IllegalStateException("STORAGE_PROVIDER=cloudinary requiere CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY y CLOUDINARY_API_SECRET.");
            }
            return new CloudinaryFileStorage(props);
        }
        if (prod) {
            throw new IllegalStateException("En producción el almacenamiento local no es persistente: configura STORAGE_PROVIDER=cloudinary.");
        }
        return new LocalFileStorage(props);
    }
}
