package com.fixflow.write.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * {@code fixflow.jwt.*}: the HS256 secret shared with S2 ({@code JWT_SECRET}) and how long a token lives.
 *
 * @param secret at least 32 bytes in UTF-8; both services use these bytes as the HMAC key
 * @param ttl    token lifetime, 8 h by contract
 */
@ConfigurationProperties("fixflow.jwt")
public record JwtProperties(String secret, Duration ttl) {

    /** HS256 needs a key of at least 256 bits. */
    static final int MIN_SECRET_BYTES = 32;

    public JwtProperties {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("JWT_SECRET is not set: copy .env.example to .env and fill it in");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("JWT_SECRET must be at least " + MIN_SECRET_BYTES + " bytes long for HS256");
        }
        if (ttl == null) {
            ttl = Duration.ofHours(8);
        }
    }

    public byte[] secretBytes() {
        return secret.getBytes(StandardCharsets.UTF_8);
    }
}
