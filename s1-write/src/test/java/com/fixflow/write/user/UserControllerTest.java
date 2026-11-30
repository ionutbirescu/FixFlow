package com.fixflow.write.user;

import com.fixflow.write.TestTokens;
import com.fixflow.write.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code POST /auth/users} and the role rules in {@code SecurityConfig}. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class UserControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestTokens tokens;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void aManagerCreatesAUserWhoCanThenLogIn() throws Exception {
        String username = uniqueUsername();

        mvc.perform(createUser(tokens.manager(), username, "secret123", "TECHNICIAN"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.role").value("TECHNICIAN"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        UserEntity saved = users.findByUsername(username).orElseThrow();
        assertThat(saved.getPasswordHash()).startsWith("$2").isNotEqualTo("secret123");
        assertThat(passwordEncoder.matches("secret123", saved.getPasswordHash())).isTrue();

        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("TECHNICIAN"));
    }

    @Test
    void aManagerCanCreateAnotherManager() throws Exception {
        mvc.perform(createUser(tokens.manager(), uniqueUsername(), "secret123", "MANAGER"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("MANAGER"));
    }

    @Test
    void aTechnicianGets403() throws Exception {
        String username = uniqueUsername();
        mvc.perform(createUser(tokens.technician(), username, "secret123", "TECHNICIAN"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Your role is not allowed to do this"));
        assertThat(users.existsByUsername(username)).isFalse();
    }

    @Test
    void withoutATokenItIs401() throws Exception {
        mvc.perform(createUser(null, uniqueUsername(), "secret123", "TECHNICIAN"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aTakenUsernameGets409() throws Exception {
        mvc.perform(createUser(tokens.manager(), "tech1", "secret123", "TECHNICIAN"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Username tech1 is already taken"));
    }

    @Test
    void missingFieldsGet400() throws Exception {
        mvc.perform(post("/auth/users").header(HttpHeaders.AUTHORIZATION, tokens.manager())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"someone\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("username, password and role (TECHNICIAN or MANAGER) are required"));
    }

    @Test
    void anUnknownRoleGets400() throws Exception {
        mvc.perform(createUser(tokens.manager(), uniqueUsername(), "secret123", "ADMIN"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anInvalidUsernameGets400() throws Exception {
        mvc.perform(createUser(tokens.manager(), "a b", "secret123", "TECHNICIAN"))
                .andExpect(status().isBadRequest());
        mvc.perform(createUser(tokens.manager(), "x".repeat(51), "secret123", "TECHNICIAN"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aShortPasswordGets400() throws Exception {
        mvc.perform(createUser(tokens.manager(), uniqueUsername(), "12345", "TECHNICIAN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("password must be at least 6 characters long"));
    }

    @Test
    void techniciansCannotChangeMachines() throws Exception {
        String id = "00000000-0000-4000-8000-000000000101";
        mvc.perform(post("/machines").header(HttpHeaders.AUTHORIZATION, tokens.technician())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/machines/" + id).header(HttpHeaders.AUTHORIZATION, tokens.technician())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/machines/" + id).header(HttpHeaders.AUTHORIZATION, tokens.technician()))
                .andExpect(status().isForbidden());
    }

    private static RequestBuilder createUser(String authorization, String username, String password, String role) {
        var request = post("/auth/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\",\"role\":\"" + role + "\"}");
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return request;
    }

    private static String uniqueUsername() {
        return "user-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
