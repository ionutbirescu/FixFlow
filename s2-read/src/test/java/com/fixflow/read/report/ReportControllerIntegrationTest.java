package com.fixflow.read.report;

import com.fixflow.contracts.model.ReportStatus;
import com.fixflow.contracts.model.Severity;
import com.fixflow.read.TestcontainersConfiguration;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("mock")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "fixflow.jwt.secret=" + ReportControllerIntegrationTest.JWT_SECRET,
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration"
})
class ReportControllerIntegrationTest {

    static final String JWT_SECRET = "fixflow-test-secret-key-with-at-least-32-bytes";

    private static final UUID TECH1_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID MANAGER_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID TECH2_ID = UUID.fromString("00000000-0000-4000-8000-000000000003");

    private static final UUID MACHINE_LATHE_ID = UUID.fromString("00000000-0000-4000-8000-000000000101");
    private static final UUID MACHINE_PRESS_ID = UUID.fromString("00000000-0000-4000-8000-000000000102");

    private static final UUID REPORT_TECH1_DONE_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID REPORT_TECH1_PENDING_ID = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID REPORT_TECH1_FAILED_ID = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final UUID REPORT_TECH2_DONE_ID = UUID.fromString("10000000-0000-4000-8000-000000000004");

    private static final UUID IMAGE_TECH1_DONE_ID = UUID.fromString("20000000-0000-4000-8000-000000000001");
    private static final UUID IMAGE_TECH1_PENDING_ID = UUID.fromString("20000000-0000-4000-8000-000000000002");
    private static final UUID IMAGE_TECH1_FAILED_ID = UUID.fromString("20000000-0000-4000-8000-000000000003");
    private static final UUID IMAGE_TECH2_DONE_ID = UUID.fromString("20000000-0000-4000-8000-000000000004");

    private static final Instant T1 = Instant.parse("2026-11-20T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-11-21T10:00:00Z");
    private static final Instant T3 = Instant.parse("2026-11-22T10:00:00Z");
    private static final Instant T4 = Instant.parse("2026-11-23T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    private String tech1Token;
    private String managerToken;

    @BeforeEach
    void setUp() throws JOSEException {
        jdbcClient.sql("DELETE FROM ai_reports").update();
        jdbcClient.sql("DELETE FROM reports").update();
        jdbcClient.sql("DELETE FROM images").update();
        jdbcClient.sql("DELETE FROM users WHERE id = :id").param("id", TECH2_ID).update();

        jdbcClient.sql("""
                INSERT INTO users (id, username, password_hash, role)
                VALUES (:id, 'tech2', '$2a$10$sBX8gEVilCmAI8aBI2KpougggvbYJ4fqtHYVYmJoNFRFwhRcCfrQe', 'TECHNICIAN')
                """)
                .param("id", TECH2_ID)
                .update();

        insertImage(IMAGE_TECH1_DONE_ID, "/data/images/" + IMAGE_TECH1_DONE_ID + ".jpg");
        insertImage(IMAGE_TECH1_PENDING_ID, "/data/images/" + IMAGE_TECH1_PENDING_ID + ".jpg");
        insertImage(IMAGE_TECH1_FAILED_ID, "/data/images/" + IMAGE_TECH1_FAILED_ID + ".png");
        insertImage(IMAGE_TECH2_DONE_ID, "/data/images/" + IMAGE_TECH2_DONE_ID + ".jpg");

        insertReport(
                REPORT_TECH1_DONE_ID,
                MACHINE_PRESS_ID,
                TECH1_ID,
                IMAGE_TECH1_DONE_ID,
                "Oil leak under the hydraulic press",
                ReportStatus.DONE,
                null,
                T1,
                T1.plusSeconds(12));
        insertAiReport(
                REPORT_TECH1_DONE_ID,
                "Hydraulic fluid is leaking from the main cylinder seal.",
                Severity.HIGH,
                List.of("Replace the cylinder seal", "Clean the floor and check fluid level"),
                LocalDate.of(2026, 11, 29));

        insertReport(
                REPORT_TECH1_PENDING_ID,
                MACHINE_LATHE_ID,
                TECH1_ID,
                IMAGE_TECH1_PENDING_ID,
                "Spindle vibration on CNC Lathe",
                ReportStatus.PENDING,
                null,
                T2,
                null);

        insertReport(
                REPORT_TECH1_FAILED_ID,
                MACHINE_PRESS_ID,
                TECH1_ID,
                IMAGE_TECH1_FAILED_ID,
                "Pressure gauge cracked",
                ReportStatus.FAILED,
                "Gemini request timed out after 30 s",
                T3,
                T3.plusSeconds(30));

        insertReport(
                REPORT_TECH2_DONE_ID,
                MACHINE_LATHE_ID,
                TECH2_ID,
                IMAGE_TECH2_DONE_ID,
                "Coolant nozzle clogged",
                ReportStatus.DONE,
                null,
                T4,
                T4.plusSeconds(8));
        insertAiReport(
                REPORT_TECH2_DONE_ID,
                "Coolant nozzle has metal chip buildup.",
                Severity.LOW,
                List.of("Flush coolant line"),
                LocalDate.of(2026, 12, 10));

        tech1Token = signJwt("tech1", TECH1_ID, "TECHNICIAN");
        managerToken = signJwt("manager1", MANAGER_ID, "MANAGER");
    }

    @Test
    void technicianSeesOnlyOwnReportsAndGets404OnAnotherUsersReport() throws Exception {
        mockMvc.perform(get("/reports")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.content[*].id", contains(
                        REPORT_TECH1_FAILED_ID.toString(),
                        REPORT_TECH1_PENDING_ID.toString(),
                        REPORT_TECH1_DONE_ID.toString())));

        mockMvc.perform(get("/reports/{id}", REPORT_TECH2_DONE_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Report " + REPORT_TECH2_DONE_ID + " not found"))
                .andExpect(jsonPath("$.path").value("/reports/" + REPORT_TECH2_DONE_ID));
    }

    @Test
    void managerSeesAllReportsAndCanFetchAnyReport() throws Exception {
        mockMvc.perform(get("/reports")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.content[*].id", contains(
                        REPORT_TECH2_DONE_ID.toString(),
                        REPORT_TECH1_FAILED_ID.toString(),
                        REPORT_TECH1_PENDING_ID.toString(),
                        REPORT_TECH1_DONE_ID.toString())));

        mockMvc.perform(get("/reports/{id}", REPORT_TECH2_DONE_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(REPORT_TECH2_DONE_ID.toString()))
                .andExpect(jsonPath("$.userId").value(TECH2_ID.toString()))
                .andExpect(jsonPath("$.status").value("DONE"));
    }

    @Test
    void filtersAndPaginationWorkAccuratelyNewestFirst() throws Exception {
        mockMvc.perform(get("/reports")
                        .param("status", "DONE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[*].id", contains(
                        REPORT_TECH2_DONE_ID.toString(),
                        REPORT_TECH1_DONE_ID.toString())));

        mockMvc.perform(get("/reports")
                        .param("machineId", MACHINE_PRESS_ID.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[*].id", contains(
                        REPORT_TECH1_FAILED_ID.toString(),
                        REPORT_TECH1_DONE_ID.toString())));

        // from is inclusive (>= T2), to is exclusive (< T4) -> T3 and T2 only
        mockMvc.perform(get("/reports")
                        .param("from", T2.toString())
                        .param("to", T4.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[*].id", contains(
                        REPORT_TECH1_FAILED_ID.toString(),
                        REPORT_TECH1_PENDING_ID.toString())));

        // Pagination: page 0 size 2, then page 1 size 2
        mockMvc.perform(get("/reports")
                        .param("page", "0")
                        .param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[*].id", contains(
                        REPORT_TECH2_DONE_ID.toString(),
                        REPORT_TECH1_FAILED_ID.toString())));

        mockMvc.perform(get("/reports")
                        .param("page", "1")
                        .param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[*].id", contains(
                        REPORT_TECH1_PENDING_ID.toString(),
                        REPORT_TECH1_DONE_ID.toString())));
    }

    @Test
    void pendingDoneAndFailedMapCleanlyToSummaryAndDetailDtos() throws Exception {
        // Summary list verifies severity & completedAt rules across all three statuses
        mockMvc.perform(get("/reports")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                // index 0: FAILED
                .andExpect(jsonPath("$.content[0].status").value("FAILED"))
                .andExpect(jsonPath("$.content[0].severity").value(nullValue()))
                .andExpect(jsonPath("$.content[0].completedAt").value(T3.plusSeconds(30).toString()))
                // index 1: PENDING
                .andExpect(jsonPath("$.content[1].status").value("PENDING"))
                .andExpect(jsonPath("$.content[1].severity").value(nullValue()))
                .andExpect(jsonPath("$.content[1].completedAt").value(nullValue()))
                // index 2: DONE
                .andExpect(jsonPath("$.content[2].status").value("DONE"))
                .andExpect(jsonPath("$.content[2].severity").value("HIGH"))
                .andExpect(jsonPath("$.content[2].completedAt").value(T1.plusSeconds(12).toString()));

        // DONE detail with AiReportResult + id_image + TEXT[] recommendations
        mockMvc.perform(get("/reports/{id}", REPORT_TECH1_DONE_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(REPORT_TECH1_DONE_ID.toString()))
                .andExpect(jsonPath("$.machineId").value(MACHINE_PRESS_ID.toString()))
                .andExpect(jsonPath("$.userId").value(TECH1_ID.toString()))
                .andExpect(jsonPath("$.imageId").value(IMAGE_TECH1_DONE_ID.toString()))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.createdAt").value(T1.toString()))
                .andExpect(jsonPath("$.completedAt").value(T1.plusSeconds(12).toString()))
                .andExpect(jsonPath("$.error").value(nullValue()))
                .andExpect(jsonPath("$.aiReport.id_image").value(IMAGE_TECH1_DONE_ID.toString()))
                .andExpect(jsonPath("$.aiReport.report").value("Hydraulic fluid is leaking from the main cylinder seal."))
                .andExpect(jsonPath("$.aiReport.severity").value("HIGH"))
                .andExpect(jsonPath("$.aiReport.recommendations", contains(
                        "Replace the cylinder seal",
                        "Clean the floor and check fluid level")))
                .andExpect(jsonPath("$.aiReport.nextServiceDate").value("2026-11-29"));

        // PENDING detail
        mockMvc.perform(get("/reports/{id}", REPORT_TECH1_PENDING_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.completedAt").value(nullValue()))
                .andExpect(jsonPath("$.error").value(nullValue()))
                .andExpect(jsonPath("$.aiReport").value(nullValue()));

        // FAILED detail
        mockMvc.perform(get("/reports/{id}", REPORT_TECH1_FAILED_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.completedAt").value(T3.plusSeconds(30).toString()))
                .andExpect(jsonPath("$.error").value("Gemini request timed out after 30 s"))
                .andExpect(jsonPath("$.aiReport").value(nullValue()));
    }

    @Test
    void invalidPageOrSizeReturns400ErrorResponse() throws Exception {
        mockMvc.perform(get("/reports")
                        .param("page", "-1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.path").value("/reports"));

        mockMvc.perform(get("/reports")
                        .param("size", "0")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.path").value("/reports"));

        mockMvc.perform(get("/reports")
                        .param("size", "101")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.path").value("/reports"));
    }

    private void insertImage(UUID id, String path) {
        jdbcClient.sql("""
                INSERT INTO images (id, path, content_type, size_bytes)
                VALUES (:id, :path, 'image/jpeg', 1024)
                """)
                .param("id", id)
                .param("path", path)
                .update();
    }

    private void insertReport(
            UUID id,
            UUID machineId,
            UUID userId,
            UUID imageId,
            String description,
            ReportStatus status,
            String error,
            Instant createdAt,
            Instant completedAt) {
        jdbcClient.sql("""
                INSERT INTO reports (id, machine_id, user_id, image_id, description, status, error, created_at, completed_at)
                VALUES (:id, :machineId, :userId, :imageId, :description, :status, :error, :createdAt, :completedAt)
                """)
                .param("id", id)
                .param("machineId", machineId)
                .param("userId", userId)
                .param("imageId", imageId)
                .param("description", description)
                .param("status", status.name())
                .param("error", error)
                .param("createdAt", Timestamp.from(createdAt))
                .param("completedAt", completedAt == null ? null : Timestamp.from(completedAt))
                .update();
    }

    private void insertAiReport(
            UUID reportId,
            String report,
            Severity severity,
            List<String> recommendations,
            LocalDate nextServiceDate) {
        jdbcClient.sql("""
                INSERT INTO ai_reports (report_id, report, severity, recommendations, next_service_date)
                VALUES (:reportId, :report, :severity, :recommendations, :nextServiceDate)
                """)
                .param("reportId", reportId)
                .param("report", report)
                .param("severity", severity.name())
                .param("recommendations", recommendations.toArray(String[]::new))
                .param("nextServiceDate", java.sql.Date.valueOf(nextServiceDate))
                .update();
    }

    private static String signJwt(String subject, UUID userId, String role) throws JOSEException {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .claim("uid", userId.toString())
                .claim("role", role)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(3600)))
                .build();
        SignedJWT signedJwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        signedJwt.sign(new MACSigner(JWT_SECRET.getBytes(StandardCharsets.UTF_8)));
        return signedJwt.serialize();
    }
}
