package com.fixflow.write.auth;

import com.fixflow.contracts.api.LoginRequest;
import com.fixflow.contracts.api.LoginResponse;
import com.fixflow.write.error.ApiException;
import com.fixflow.write.user.UserEntity;
import com.fixflow.write.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    static final String BAD_CREDENTIALS = "Wrong username or password";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    /** Checked when the username doesn't exist, so a wrong username takes as long as a wrong password. */
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.dummyHash = passwordEncoder.encode("no-such-user");
    }

    /**
     * Checks the password against the BCrypt hash in {@code users} and issues a JWT.
     *
     * @throws ApiException 400 when a field is missing, 401 when the username or password is wrong
     */
    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        String username = request == null || request.username() == null ? "" : request.username().strip();
        String password = request == null || request.password() == null ? "" : request.password();
        if (username.isEmpty() || password.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "username and password are required");
        }

        Optional<UserEntity> user = users.findByUsername(username);
        boolean matches = passwordEncoder.matches(password, user.map(UserEntity::getPasswordHash).orElse(dummyHash));
        if (user.isEmpty() || !matches) {
            log.info("Failed login for username '{}'", username);
            throw new ApiException(HttpStatus.UNAUTHORIZED, BAD_CREDENTIALS);
        }

        UserEntity found = user.get();
        log.info("User '{}' logged in as {}", found.getUsername(), found.getRole());
        return new LoginResponse(jwtService.issueToken(found), found.getRole());
    }
}
