package com.fixflow.read.security;

import com.fixflow.contracts.model.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurrentUserTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");

    private final CurrentUser currentUser = new CurrentUser();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void readsTechnicianFromUidClaim() {
        JwtAuthenticationToken token = tokenWith(
                Map.of("sub", "tech1", "uid", USER_ID.toString(), "role", "TECHNICIAN"),
                List.of(new SimpleGrantedAuthority("ROLE_TECHNICIAN")));

        AuthenticatedUser user = currentUser.from(token);

        assertThat(user.userId()).isEqualTo(USER_ID);
        assertThat(user.username()).isEqualTo("tech1");
        assertThat(user.role()).isEqualTo(Role.TECHNICIAN);
        assertThat(user.isManager()).isFalse();
        assertThat(currentUser.isManager(token)).isFalse();
    }

    @Test
    void readsManagerFromUserIdClaimAndSecurityContext() {
        JwtAuthenticationToken token = tokenWith(
                Map.of("sub", "manager1", "userId", USER_ID.toString(), "role", "MANAGER"),
                List.of(new SimpleGrantedAuthority("ROLE_MANAGER")));
        SecurityContextHolder.getContext().setAuthentication(token);

        AuthenticatedUser user = currentUser.get();

        assertThat(user.userId()).isEqualTo(USER_ID);
        assertThat(user.username()).isEqualTo("manager1");
        assertThat(user.role()).isEqualTo(Role.MANAGER);
        assertThat(user.isManager()).isTrue();
        assertThat(currentUser.username()).isEqualTo("manager1");
        assertThat(currentUser.userId()).isEqualTo(USER_ID);
        assertThat(currentUser.role()).isEqualTo(Role.MANAGER);
        assertThat(currentUser.isManager()).isTrue();
    }

    @Test
    void fallsBackToAuthorityWhenRoleClaimIsAbsent() {
        JwtAuthenticationToken token = tokenWith(
                Map.of("sub", "manager1", "user_id", USER_ID.toString()),
                List.of(new SimpleGrantedAuthority("ROLE_MANAGER")));

        assertThat(currentUser.role(token)).isEqualTo(Role.MANAGER);
        assertThat(currentUser.isManager(token)).isTrue();
        assertThat(currentUser.userId(token)).isEqualTo(USER_ID);
    }

    @Test
    void rejectsMissingOrInvalidClaims() {
        JwtAuthenticationToken missingUid = tokenWith(
                Map.of("sub", "tech1", "role", "TECHNICIAN"),
                List.of(new SimpleGrantedAuthority("ROLE_TECHNICIAN")));
        JwtAuthenticationToken invalidUid = tokenWith(
                Map.of("sub", "tech1", "uid", "not-a-uuid", "role", "TECHNICIAN"),
                List.of(new SimpleGrantedAuthority("ROLE_TECHNICIAN")));
        JwtAuthenticationToken invalidRole = tokenWith(
                Map.of("sub", "tech1", "uid", USER_ID.toString(), "role", "ADMIN"),
                List.of());

        assertThat(currentUser.findUserId(missingUid)).isEmpty();
        assertThatThrownBy(() -> currentUser.userId(missingUid))
                .isInstanceOf(InsufficientAuthenticationException.class);
        assertThatThrownBy(() -> currentUser.userId(invalidUid))
                .isInstanceOf(InsufficientAuthenticationException.class);
        assertThatThrownBy(() -> currentUser.role(invalidRole))
                .isInstanceOf(InsufficientAuthenticationException.class);
        assertThatThrownBy(currentUser::get)
                .isInstanceOf(InsufficientAuthenticationException.class);
    }

    private static JwtAuthenticationToken tokenWith(
            Map<String, Object> claims, List<SimpleGrantedAuthority> authorities) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "HS256")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(3600))
                .claims(c -> c.putAll(claims))
                .build();
        return new JwtAuthenticationToken(jwt, authorities, (String) claims.get("sub"));
    }
}
