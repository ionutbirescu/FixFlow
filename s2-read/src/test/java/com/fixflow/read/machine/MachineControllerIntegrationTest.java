package com.fixflow.read.machine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.model.MaintenanceType;
import com.fixflow.read.TestcontainersConfiguration;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("mock")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "fixflow.jwt.secret=" + MachineControllerIntegrationTest.JWT_SECRET,
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration"
})
class MachineControllerIntegrationTest {

    static final String JWT_SECRET = "fixflow-test-secret-key-with-at-least-32-bytes";

    private static final UUID TECH1_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID MANAGER_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID CNC_LATHE_ID = UUID.fromString("00000000-0000-4000-8000-000000000101");
    private static final UUID EMPTY_MACHINE_ID = UUID.fromString("30000000-0000-4000-8000-000000000001");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private ObjectMapper objectMapper;

    private String techToken;
    private String managerToken;

    @BeforeEach
    void setUp() throws JOSEException {
        techToken = signJwt("tech1", TECH1_ID, "TECHNICIAN");
        managerToken = signJwt("manager1", MANAGER_ID, "MANAGER");
    }

    @AfterEach
    void tearDown() {
        jdbcClient.sql("DELETE FROM machines WHERE id = :id")
                .param("id", EMPTY_MACHINE_ID)
                .update();
    }

    @Test
    void unauthenticatedRequestsReturn401ErrorResponse() throws Exception {
        mockMvc.perform(get("/machines"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.path").value("/machines"));

        mockMvc.perform(get("/machines/{id}/history", CNC_LATHE_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.path").value("/machines/" + CNC_LATHE_ID + "/history"));
    }

    @Test
    void listMachinesReturnsSeededMachinesSortedByNameForTechnicianAndManager() throws Exception {
        for (String token : List.of(techToken, managerToken)) {
            mockMvc.perform(get("/machines")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$", hasSize(5)))
                    .andExpect(jsonPath("$[*].name", contains(
                            "Air Compressor 04",
                            "CNC Lathe 01",
                            "Conveyor Belt 03",
                            "Hydraulic Press 02",
                            "Welding Robot 05")))
                    .andExpect(jsonPath("$[0].id").value("00000000-0000-4000-8000-000000000104"))
                    .andExpect(jsonPath("$[0].model").value("Atlas Copco GA 30"))
                    .andExpect(jsonPath("$[0].location").value("Compressor room"))
                    .andExpect(jsonPath("$[0].installedAt").value("2020-01-20"))
                    .andExpect(jsonPath("$[0].serviceIntervalDays").value(180))
                    .andExpect(jsonPath("$[1].id").value(CNC_LATHE_ID.toString()))
                    .andExpect(jsonPath("$[1].model").value("Haas ST-10"))
                    .andExpect(jsonPath("$[1].location").value("Hall A"))
                    .andExpect(jsonPath("$[1].installedAt").value("2021-03-10"))
                    .andExpect(jsonPath("$[1].serviceIntervalDays").value(90));
        }
    }

    @Test
    void getMachineHistoryReturnsEventsNewestFirstWithIsoUtcAndMaintenanceType() throws Exception {
        String body = mockMvc.perform(get("/machines/{id}/history", CNC_LATHE_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + techToken))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(6)))
                .andExpect(jsonPath("$[0].machineId").value(CNC_LATHE_ID.toString()))
                .andExpect(jsonPath("$[0].id", notNullValue()))
                .andExpect(jsonPath("$[0].performedBy").value("tech1"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode array = objectMapper.readTree(body);
        List<Instant> timestamps = new ArrayList<>();
        for (JsonNode node : array) {
            String performedAtText = node.get("performedAt").asText();
            assertThat(performedAtText).endsWith("Z");
            timestamps.add(Instant.parse(performedAtText));
            MaintenanceType.valueOf(node.get("type").asText());
            assertThat(node.get("description").asText()).isNotBlank();
        }
        assertThat(timestamps).isSortedAccordingTo((a, b) -> b.compareTo(a));
    }

    @Test
    void getMachineHistoryForMachineWithNoEventsReturnsEmptyArray() throws Exception {
        jdbcClient.sql("""
                INSERT INTO machines (id, name, model, location, installed_at, service_interval_days)
                VALUES (:id, 'Laser Cutter 06', 'Trumpf 3030', 'Hall C', :installedAt, 120)
                """)
                .param("id", EMPTY_MACHINE_ID)
                .param("installedAt", Date.valueOf(LocalDate.of(2025, 1, 15)))
                .update();

        mockMvc.perform(get("/machines/{id}/history", EMPTY_MACHINE_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void getMachineHistoryForNonexistentMachineReturns404ErrorResponse() throws Exception {
        UUID missingId = UUID.randomUUID();
        mockMvc.perform(get("/machines/{id}/history", missingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + techToken))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Machine " + missingId + " not found"))
                .andExpect(jsonPath("$.path").value("/machines/" + missingId + "/history"));
    }

    @Test
    void getMachineHistoryWithInvalidUuidReturns400ErrorResponse() throws Exception {
        mockMvc.perform(get("/machines/not-a-uuid/history")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + techToken))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.path").value("/machines/not-a-uuid/history"));
    }

    private static String signJwt(String subject, UUID userId, String role) throws JOSEException {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .claim("uid", userId.toString())
                .claim("role", role)
                .issueTime(java.util.Date.from(now))
                .expirationTime(java.util.Date.from(now.plusSeconds(3600)))
                .build();
        SignedJWT signedJwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        signedJwt.sign(new MACSigner(JWT_SECRET.getBytes(StandardCharsets.UTF_8)));
        return signedJwt.serialize();
    }
}
