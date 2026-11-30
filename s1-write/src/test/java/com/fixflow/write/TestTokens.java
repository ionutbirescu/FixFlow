package com.fixflow.write;

import com.fixflow.write.auth.JwtService;
import com.fixflow.write.user.UserRepository;
import org.springframework.stereotype.Component;

/** Real S1 tokens for the seeded users, for tests that call protected endpoints. */
@Component
public class TestTokens {

    private final JwtService jwtService;
    private final UserRepository users;

    public TestTokens(JwtService jwtService, UserRepository users) {
        this.jwtService = jwtService;
        this.users = users;
    }

    /** {@code Authorization} header value for {@code tech1} (TECHNICIAN). */
    public String technician() {
        return bearer("tech1");
    }

    /** {@code Authorization} header value for {@code manager1} (MANAGER). */
    public String manager() {
        return bearer("manager1");
    }

    public String bearer(String username) {
        return "Bearer " + jwtService.issueToken(users.findByUsername(username).orElseThrow());
    }
}
