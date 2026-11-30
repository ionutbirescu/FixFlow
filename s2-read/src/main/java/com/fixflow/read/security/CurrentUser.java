package com.fixflow.read.security;

import com.fixflow.contracts.model.Role;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the authenticated user's username, userId, and role from a {@link JwtAuthenticationToken}.
 */
@Component
public class CurrentUser {

    private static final List<String> USER_ID_CLAIMS = List.of("uid", "userId", "user_id");

    public AuthenticatedUser from(JwtAuthenticationToken authentication) {
        JwtAuthenticationToken token = requireToken(authentication);
        return new AuthenticatedUser(userId(token), username(token), role(token));
    }

    public AuthenticatedUser get() {
        return from(currentAuthentication());
    }

    public String username(JwtAuthenticationToken authentication) {
        JwtAuthenticationToken token = requireToken(authentication);
        String subject = token.getName();
        if (!StringUtils.hasText(subject)) {
            subject = token.getToken().getSubject();
        }
        if (!StringUtils.hasText(subject)) {
            throw new InsufficientAuthenticationException("JWT is missing subject claim");
        }
        return subject;
    }

    public String username() {
        return username(currentAuthentication());
    }

    public UUID userId(JwtAuthenticationToken authentication) {
        return findUserId(authentication)
                .orElseThrow(() -> new InsufficientAuthenticationException("JWT is missing userId claim"));
    }

    public UUID userId() {
        return userId(currentAuthentication());
    }

    public Optional<UUID> findUserId(JwtAuthenticationToken authentication) {
        Jwt jwt = requireToken(authentication).getToken();
        for (String claimName : USER_ID_CLAIMS) {
            Object raw = jwt.getClaims().get(claimName);
            if (raw != null) {
                return Optional.of(parseUuid(raw, claimName));
            }
        }
        return Optional.empty();
    }

    public Role role(JwtAuthenticationToken authentication) {
        JwtAuthenticationToken token = requireToken(authentication);
        String roleClaim = token.getToken().getClaimAsString("role");
        if (StringUtils.hasText(roleClaim)) {
            try {
                return Role.valueOf(roleClaim);
            } catch (IllegalArgumentException ex) {
                throw new InsufficientAuthenticationException("JWT contains invalid role claim");
            }
        }
        for (GrantedAuthority authority : token.getAuthorities()) {
            String name = authority.getAuthority();
            if ("ROLE_MANAGER".equals(name)) {
                return Role.MANAGER;
            }
            if ("ROLE_TECHNICIAN".equals(name)) {
                return Role.TECHNICIAN;
            }
        }
        throw new InsufficientAuthenticationException("JWT is missing role claim");
    }

    public Role role() {
        return role(currentAuthentication());
    }

    public boolean isManager(JwtAuthenticationToken authentication) {
        return role(authentication) == Role.MANAGER;
    }

    public boolean isManager() {
        return isManager(currentAuthentication());
    }

    private static JwtAuthenticationToken currentAuthentication() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuth) {
            return jwtAuth;
        }
        throw new InsufficientAuthenticationException("No authenticated JWT present");
    }

    private static JwtAuthenticationToken requireToken(JwtAuthenticationToken authentication) {
        if (authentication == null) {
            throw new InsufficientAuthenticationException("No authenticated JWT present");
        }
        return authentication;
    }

    private static UUID parseUuid(Object raw, String claimName) {
        if (raw instanceof UUID uuid) {
            return uuid;
        }
        if (raw instanceof String text && StringUtils.hasText(text)) {
            try {
                return UUID.fromString(text.strip());
            } catch (IllegalArgumentException ex) {
                throw new InsufficientAuthenticationException("JWT contains invalid " + claimName + " claim", ex);
            }
        }
        throw new InsufficientAuthenticationException("JWT contains invalid " + claimName + " claim");
    }
}
