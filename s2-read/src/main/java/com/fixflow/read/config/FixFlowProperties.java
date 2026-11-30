package com.fixflow.read.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Configuration properties under {@code fixflow.*} for JWT validation and CORS.
 */
@ConfigurationProperties(prefix = "fixflow")
public record FixFlowProperties(Jwt jwt, Cors cors) {

    public FixFlowProperties {
        if (jwt == null) {
            jwt = new Jwt(null);
        }
        if (cors == null) {
            cors = new Cors(List.of("http://localhost:3000"));
        }
    }

    public record Jwt(String secret) {
    }

    public record Cors(List<String> allowedOrigins) {

        public Cors {
            allowedOrigins = allowedOrigins == null
                    ? List.of()
                    : allowedOrigins.stream()
                            .map(String::trim)
                            .filter(origin -> !origin.isEmpty())
                            .toList();
        }
    }
}
