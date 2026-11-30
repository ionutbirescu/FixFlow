package com.fixflow.write.auth;

import com.fixflow.write.config.JwtProperties;
import com.fixflow.write.user.UserEntity;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Clock;
import java.time.Instant;

/**
 * Issues and validates FixFlow's JWTs: HS256 with the shared {@code JWT_SECRET}, valid for 8 hours.
 *
 * <p>Claims, which S2 and the client rely on:
 * <ul>
 *   <li>{@code sub}: the username (shown by the client)</li>
 *   <li>{@value #USER_ID_CLAIM}: the user's UUID (S2 uses it to show technicians only their own reports)</li>
 *   <li>{@value #ROLE_CLAIM}: {@code TECHNICIAN} or {@code MANAGER}</li>
 *   <li>{@code iat}, {@code exp}</li>
 * </ul>
 */
@Service
public class JwtService {

    public static final String USER_ID_CLAIM = "uid";
    public static final String ROLE_CLAIM = "role";

    private final JwtProperties properties;
    private final SecretKey key;
    private final JwtEncoder encoder;
    private final Clock clock;

    public JwtService(JwtProperties properties, Clock clock) {
        this.properties = properties;
        this.key = new SecretKeySpec(properties.secretBytes(), "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.clock = clock;
    }

    public String issueToken(UserEntity user) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(user.getUsername())
                .claim(USER_ID_CLAIM, user.getId().toString())
                .claim(ROLE_CLAIM, user.getRole().name())
                .issuedAt(now)
                .expiresAt(now.plus(properties.ttl()))
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    /** Validates the signature (HS256 only) and the expiry, as S2 does. */
    public JwtDecoder decoder() {
        return NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    }
}
