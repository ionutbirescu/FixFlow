package com.fixflow.write.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.write.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code POST /auth/login} against the seeded users ({@code tech1} and {@code manager1}, password {@code fixflow}). */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void logsInWithTheSeededPasswordAndReturnsAnHs256TokenValidFor8Hours() throws Exception {
        String body = mvc.perform(login("tech1", "fixflow"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("TECHNICIAN"))
                .andReturn().getResponse().getContentAsString();

        String token = objectMapper.readTree(body).get("token").asText();
        Jwt jwt = jwtDecoder.decode(token);
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
        assertThat(jwt.getSubject()).isEqualTo("tech1");
        assertThat(jwt.getClaimAsString(JwtService.USER_ID_CLAIM)).isEqualTo("00000000-0000-4000-8000-000000000001");
        assertThat(jwt.getClaimAsString(JwtService.ROLE_CLAIM)).isEqualTo("TECHNICIAN");
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofHours(8));
    }

    @Test
    void returnsTheManagerRole() throws Exception {
        mvc.perform(login("manager1", "fixflow"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("MANAGER"));
    }

    @Test
    void rejectsAWrongPasswordWith401() throws Exception {
        mvc.perform(login("tech1", "wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value(AuthService.BAD_CREDENTIALS))
                .andExpect(jsonPath("$.path").value("/auth/login"))
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    void rejectsAnUnknownUsernameWithTheSameMessage() throws Exception {
        mvc.perform(login("nobody", "fixflow"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value(AuthService.BAD_CREDENTIALS));
    }

    @Test
    void rejectsMissingFieldsWith400() throws Exception {
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"tech1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("username and password are required"));
    }

    @Test
    void rejectsABodyThatIsNotJsonWith400() throws Exception {
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void answersTheCorsPreflightFromTheClient() throws Exception {
        mvc.perform(options("/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"));
    }

    @Test
    void otherEndpointsNeedAToken() throws Exception {
        mvc.perform(get("/anything"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Missing, invalid or expired token"));
    }

    @Test
    void theIssuedTokenIsAcceptedByS1() throws Exception {
        String body = mvc.perform(login("tech1", "fixflow")).andReturn().getResponse().getContentAsString();
        JsonNode response = objectMapper.readTree(body);

        // Authenticated, so an unknown path is a 404 instead of a 401
        mvc.perform(get("/anything").header(HttpHeaders.AUTHORIZATION, "Bearer " + response.get("token").asText()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/anything").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());
    }

    private static org.springframework.test.web.servlet.RequestBuilder login(String username, String password) {
        return post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
    }
}
