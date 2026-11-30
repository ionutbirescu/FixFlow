package com.fixflow.write.user;

import com.fixflow.contracts.api.CreateUserRequest;
import com.fixflow.contracts.api.UserDto;
import com.fixflow.write.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    /** Letters, digits, dot, dash and underscore; the column is {@code VARCHAR(50)}. */
    static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{3,50}");
    static final int MIN_PASSWORD_LENGTH = 6;
    /** BCrypt only uses the first 72 bytes, and Spring's encoder refuses longer passwords. */
    static final int MAX_PASSWORD_BYTES = 72;

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public UserService(UserRepository users, PasswordEncoder passwordEncoder, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /**
     * Creates a login with a BCrypt-hashed password.
     *
     * @throws ApiException 400 for a missing or invalid field, 409 when the username is taken
     */
    @Transactional
    public UserDto create(CreateUserRequest request) {
        String username = request == null || request.username() == null ? "" : request.username().strip();
        String password = request == null || request.password() == null ? "" : request.password();
        if (username.isEmpty() || password.isEmpty() || request.role() == null) {
            throw badRequest("username, password and role (TECHNICIAN or MANAGER) are required");
        }
        if (!USERNAME.matcher(username).matches()) {
            throw badRequest("username must be 3 to 50 letters, digits, dots, dashes or underscores");
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw badRequest("password must be at least " + MIN_PASSWORD_LENGTH + " characters long");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw badRequest("password must be at most " + MAX_PASSWORD_BYTES + " bytes long");
        }
        if (users.existsByUsername(username)) {
            throw usernameTaken(username);
        }

        UserEntity user = new UserEntity(UUID.randomUUID(), username, passwordEncoder.encode(password),
                request.role(), clock.instant());
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Another request created the same username between the check and the insert
            throw usernameTaken(username);
        }
        log.info("Created user '{}' with role {}", username, user.getRole());
        return new UserDto(user.getId(), user.getUsername(), user.getRole());
    }

    private static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    private static ApiException usernameTaken(String username) {
        return new ApiException(HttpStatus.CONFLICT, "Username " + username + " is already taken");
    }
}
