package com.fixflow.write.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/** {@code fixflow.cors.allowed-origins}: the browser origins allowed to call S1 (the React client). */
@ConfigurationProperties("fixflow.cors")
public record CorsProperties(List<String> allowedOrigins) {

    public CorsProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
    }
}
