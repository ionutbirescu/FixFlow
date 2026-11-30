package com.fixflow.write.user;

import com.fixflow.contracts.api.CreateUserRequest;
import com.fixflow.contracts.api.UserDto;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /** {@code POST /auth/users} (MANAGER only, see {@code SecurityConfig}): 201 with the new user, 400, 403 or 409. */
    @PostMapping("/auth/users")
    @ResponseStatus(HttpStatus.CREATED)
    public UserDto create(@RequestBody CreateUserRequest request) {
        return userService.create(request);
    }
}
