package com.fixflow.read.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.model.ReportStatus;
import com.fixflow.read.config.SecurityConfig;
import com.fixflow.read.error.GlobalExceptionHandler;
import com.fixflow.read.error.ResourceNotFoundException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = SecurityAndExceptionHandlingTest.ProbeController.class,
        properties = "fixflow.jwt.secret=" + SecurityAndExceptionHandlingTest.JWT_SECRET)
@Import({
        SecurityConfig.class,
        GlobalExceptionHandler.class,
        CurrentUser.class,
        SecurityAndExceptionHandlingTest.ProbeController.class
})
class SecurityAndExceptionHandlingTest {

    static final String JWT_SECRET = "fixflow-test-secret-key-with-at-least-32-bytes";
    private static final String WRONG_SECRET = "wrong-test-secret-key-with-at-least-32-bytes";
    private static final UUID TECH_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID MANAGER_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccessDeniedHandler accessDeniedHandler;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private Environment environment;

    @Test
    void unauthenticatedRequestReturns401ErrorResponse() throws Exception {
        mockMvc.perform(get("/probe/whoami"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.timestamp", notNullValue()))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message", notNullValue()))
                .andExpect(jsonPath("$.path").value("/probe/whoami"));
    }

    @Test
    void validHs256TechnicianJwtAuthenticatesAndMapsRole() throws Exception {
        String token = signJwt(JWT_SECRET, "tech1", TECH_ID, "TECHNICIAN", Instant.now().plusSeconds(3600));

        mockMvc.perform(get("/probe/whoami").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("tech1"))
                .andExpect(jsonPath("$.userId").value(TECH_ID.toString()))
                .andExpect(jsonPath("$.role").value("TECHNICIAN"))
                .andExpect(jsonPath("$.manager").value(false))
                .andExpect(jsonPath("$.authorities", hasItem("ROLE_TECHNICIAN")));
    }

    @Test
    void validHs256ManagerJwtAuthenticatesAndAccessesManagerEndpoint() throws Exception {
        String token = signJwt(JWT_SECRET, "manager1", MANAGER_ID, "MANAGER", Instant.now().plusSeconds(3600));

        mockMvc.perform(get("/probe/whoami").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("manager1"))
                .andExpect(jsonPath("$.userId").value(MANAGER_ID.toString()))
                .andExpect(jsonPath("$.role").value("MANAGER"))
                .andExpect(jsonPath("$.manager").value(true))
                .andExpect(jsonPath("$.authorities", hasItem("ROLE_MANAGER")));

        mockMvc.perform(get("/probe/manager-only").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void technicianCallingManagerEndpointReturns403ErrorResponse() throws Exception {
        String token = signJwt(JWT_SECRET, "tech1", TECH_ID, "TECHNICIAN", Instant.now().plusSeconds(3600));

        mockMvc.perform(get("/probe/manager-only").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.timestamp", notNullValue()))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(jsonPath("$.path").value("/probe/manager-only"));
    }

    @Test
    void expiredJwtReturns401ErrorResponse() throws Exception {
        String expired = signJwt(JWT_SECRET, "tech1", TECH_ID, "TECHNICIAN", Instant.now().minusSeconds(300));

        mockMvc.perform(get("/probe/whoami").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("invalid_token")))
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.path").value("/probe/whoami"));
    }

    @Test
    void wrongSecretJwtReturns401ErrorResponse() throws Exception {
        String badSignature = signJwt(WRONG_SECRET, "tech1", TECH_ID, "TECHNICIAN", Instant.now().plusSeconds(3600));

        mockMvc.perform(get("/probe/whoami").header(HttpHeaders.AUTHORIZATION, "Bearer " + badSignature))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("invalid_token")))
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.path").value("/probe/whoami"));
    }

    @Test
    void malformedJwtReturns401ErrorResponse() throws Exception {
        mockMvc.perform(get("/probe/whoami").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.path").value("/probe/whoami"));
    }

    @Test
    void corsPreflightFromAllowedOriginSucceeds() throws Exception {
        mockMvc.perform(options("/probe/whoami")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString("GET")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString("OPTIONS")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("Authorization")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("Content-Type")));
    }

    @Test
    void corsPreflightFromDisallowedOriginIsRejected() throws Exception {
        mockMvc.perform(options("/probe/whoami")
                        .header(HttpHeaders.ORIGIN, "http://evil.example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void badUuidAndQueryParamsReturn400ErrorResponse() throws Exception {
        String token = signJwt(JWT_SECRET, "tech1", TECH_ID, "TECHNICIAN", Instant.now().plusSeconds(3600));

        mockMvc.perform(get("/probe/items/not-a-uuid").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message", containsString("Invalid UUID")))
                .andExpect(jsonPath("$.path").value("/probe/items/not-a-uuid"));

        mockMvc.perform(get("/probe/filter")
                        .param("status", "INVALID_STATUS")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.path").value("/probe/filter"));

        mockMvc.perform(get("/probe/filter")
                        .param("from", "not-an-instant")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.path").value("/probe/filter"));

        mockMvc.perform(get("/probe/required").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message", containsString("machineId")))
                .andExpect(jsonPath("$.path").value("/probe/required"));

        mockMvc.perform(get("/probe/bad-arg").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("size must be between 1 and 100"))
                .andExpect(jsonPath("$.path").value("/probe/bad-arg"));
    }

    @Test
    void unknownPathReturns404ErrorResponse() throws Exception {
        String token = signJwt(JWT_SECRET, "tech1", TECH_ID, "TECHNICIAN", Instant.now().plusSeconds(3600));

        mockMvc.perform(get("/probe/does-not-exist").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.path").value("/probe/does-not-exist"));
    }

    @Test
    void accessDeniedHandlerWrites403ErrorResponseJson() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/probe/restricted");
        MockHttpServletResponse response = new MockHttpServletResponse();

        accessDeniedHandler.handle(request, response, new AccessDeniedException("Forbidden"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        JsonNode json = objectMapper.readTree(response.getContentAsByteArray());
        assertThat(json.get("status").asInt()).isEqualTo(403);
        assertThat(json.get("error").asText()).isEqualTo("Forbidden");
        assertThat(json.get("message").asText()).isEqualTo("Access denied");
        assertThat(json.get("path").asText()).isEqualTo("/probe/restricted");
        assertThat(json.get("timestamp").asText()).isNotBlank();
    }

    @Test
    void applicationYmlDefaultsAreLoaded() {
        assertThat(environment.getProperty("server.port", Integer.class)).isEqualTo(8082);
        assertThat(environment.getProperty("spring.flyway.enabled", Boolean.class)).isFalse();
        assertThat(environment.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://localhost:5432/fixflow");
        assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("fixflow");
        assertThat(environment.getProperty("spring.datasource.password")).isEqualTo("fixflow");
        assertThat(environment.getProperty("fixflow.cors.allowed-origins"))
                .isEqualTo("http://localhost:3000");
    }

    @Test
    void resourceNotFoundReturns404ErrorResponse() throws Exception {
        String token = signJwt(JWT_SECRET, "tech1", TECH_ID, "TECHNICIAN", Instant.now().plusSeconds(3600));
        UUID missingId = UUID.fromString("3f0e2c1a-5b6d-4e7f-8a9b-0c1d2e3f4a5b");

        mockMvc.perform(get("/probe/items/" + missingId).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Report " + missingId + " not found"))
                .andExpect(jsonPath("$.path").value("/probe/items/" + missingId));
    }

    @Test
    void unexpectedExceptionReturns500WithoutLeakingInternalDetails() throws Exception {
        String token = signJwt(JWT_SECRET, "tech1", TECH_ID, "TECHNICIAN", Instant.now().plusSeconds(3600));

        mockMvc.perform(get("/probe/boom").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isInternalServerError())
                .andExpect(contentTypeJson())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.error").value("Internal Server Error"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.path").value("/probe/boom"));
    }

    private static org.springframework.test.web.servlet.ResultMatcher contentTypeJson() {
        return org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                .contentTypeCompatibleWith(MediaType.APPLICATION_JSON);
    }

    private static String signJwt(
            String secret, String subject, UUID userId, String role, Instant expiresAt) throws JOSEException {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .claim("uid", userId.toString())
                .claim("role", role)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .build();
        SignedJWT signedJwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        signedJwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return signedJwt.serialize();
    }

    @TestComponent
    @RestController
    @RequestMapping("/probe")
    static class ProbeController {

        private final CurrentUser currentUser;

        ProbeController(CurrentUser currentUser) {
            this.currentUser = currentUser;
        }

        @GetMapping("/whoami")
        Map<String, Object> whoAmI(JwtAuthenticationToken authentication) {
            AuthenticatedUser user = currentUser.from(authentication);
            List<String> authorities = authentication.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .toList();
            return Map.of(
                    "username", user.username(),
                    "userId", user.userId().toString(),
                    "role", user.role().name(),
                    "manager", user.isManager(),
                    "authorities", authorities);
        }

        @GetMapping("/manager-only")
        @PreAuthorize("hasRole('MANAGER')")
        Map<String, Object> managerOnly() {
            return Map.of("ok", true);
        }

        @GetMapping("/items/{id}")
        void getItem(@PathVariable UUID id) {
            throw new ResourceNotFoundException("Report", id);
        }

        @GetMapping("/filter")
        Map<String, Object> filter(
                @RequestParam(required = false) ReportStatus status,
                @RequestParam(required = false) Instant from) {
            return Map.of(
                    "status", status == null ? "" : status.name(),
                    "from", from == null ? "" : from.toString());
        }

        @GetMapping("/required")
        Map<String, Object> required(@RequestParam UUID machineId) {
            return Map.of("machineId", machineId.toString());
        }

        @GetMapping("/bad-arg")
        void badArg() {
            throw new IllegalArgumentException("size must be between 1 and 100");
        }

        @GetMapping("/boom")
        void boom() {
            throw new IllegalStateException("internal database detail that must not leak");
        }
    }
}
