package com.fixflow.read.image;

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
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("mock")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "fixflow.jwt.secret=" + ImageControllerIntegrationTest.JWT_SECRET,
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration"
})
class ImageControllerIntegrationTest {

    static final String JWT_SECRET = "fixflow-test-secret-key-with-at-least-32-bytes";

    private static final UUID TECH1_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID MANAGER_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID TECH2_ID = UUID.fromString("00000000-0000-4000-8000-000000000004");

    private static final UUID MACHINE_ID = UUID.fromString("00000000-0000-4000-8000-000000000101");

    private static final UUID IMAGE_TECH1_JPEG_ID = UUID.fromString("40000000-0000-4000-8000-000000000001");
    private static final UUID IMAGE_TECH1_PNG_ID = UUID.fromString("40000000-0000-4000-8000-000000000002");
    private static final UUID IMAGE_TECH2_JPEG_ID = UUID.fromString("40000000-0000-4000-8000-000000000003");
    private static final UUID IMAGE_MISSING_FILE_ID = UUID.fromString("40000000-0000-4000-8000-000000000004");

    private static final UUID REPORT_TECH1_JPEG_ID = UUID.fromString("50000000-0000-4000-8000-000000000001");
    private static final UUID REPORT_TECH1_PNG_ID = UUID.fromString("50000000-0000-4000-8000-000000000002");
    private static final UUID REPORT_TECH2_JPEG_ID = UUID.fromString("50000000-0000-4000-8000-000000000003");
    private static final UUID REPORT_MISSING_FILE_ID = UUID.fromString("50000000-0000-4000-8000-000000000004");

    private static final byte[] JPEG_BYTES = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3, 4};
    private static final byte[] PNG_BYTES = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 9, 8};
    private static final byte[] TECH2_JPEG_BYTES = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 5, 6, 7};

    @TempDir
    Path tempDir;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    private String tech1Token;
    private String managerToken;
    private Path missingFilePath;

    @BeforeEach
    void setUp() throws IOException, JOSEException {
        cleanUpTestRows();

        jdbcClient.sql("""
                INSERT INTO users (id, username, password_hash, role)
                VALUES (:id, 'tech2_img', '$2a$10$sBX8gEVilCmAI8aBI2KpougggvbYJ4fqtHYVYmJoNFRFwhRcCfrQe', 'TECHNICIAN')
                """)
                .param("id", TECH2_ID)
                .update();

        Path jpegPath = tempDir.resolve(IMAGE_TECH1_JPEG_ID + ".jpg");
        Path pngPath = tempDir.resolve(IMAGE_TECH1_PNG_ID + ".png");
        Path tech2JpegPath = tempDir.resolve(IMAGE_TECH2_JPEG_ID + ".jpg");
        missingFilePath = tempDir.resolve("missing-secret-dir").resolve(IMAGE_MISSING_FILE_ID + ".jpg");

        Files.write(jpegPath, JPEG_BYTES);
        Files.write(pngPath, PNG_BYTES);
        Files.write(tech2JpegPath, TECH2_JPEG_BYTES);

        insertImage(IMAGE_TECH1_JPEG_ID, jpegPath, "image/jpeg", JPEG_BYTES.length);
        insertImage(IMAGE_TECH1_PNG_ID, pngPath, "image/png", PNG_BYTES.length);
        insertImage(IMAGE_TECH2_JPEG_ID, tech2JpegPath, "image/jpeg", TECH2_JPEG_BYTES.length);
        insertImage(IMAGE_MISSING_FILE_ID, missingFilePath, "image/jpeg", 128);

        insertPendingReport(REPORT_TECH1_JPEG_ID, TECH1_ID, IMAGE_TECH1_JPEG_ID);
        insertPendingReport(REPORT_TECH1_PNG_ID, TECH1_ID, IMAGE_TECH1_PNG_ID);
        insertPendingReport(REPORT_TECH2_JPEG_ID, TECH2_ID, IMAGE_TECH2_JPEG_ID);
        insertPendingReport(REPORT_MISSING_FILE_ID, TECH1_ID, IMAGE_MISSING_FILE_ID);

        tech1Token = signJwt("tech1", TECH1_ID, "TECHNICIAN");
        managerToken = signJwt("manager1", MANAGER_ID, "MANAGER");
    }

    @AfterEach
    void tearDown() {
        cleanUpTestRows();
    }

    @Test
    void unauthenticatedRequestReturns401ErrorResponse() throws Exception {
        mockMvc.perform(get("/images/{id}", IMAGE_TECH1_JPEG_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.path").value("/images/" + IMAGE_TECH1_JPEG_ID));
    }

    @Test
    void technicianDownloadsOwnJpegAndPngImages() throws Exception {
        mockMvc.perform(get("/images/{id}", IMAGE_TECH1_JPEG_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, JPEG_BYTES.length))
                .andExpect(content().bytes(JPEG_BYTES));

        mockMvc.perform(get("/images/{id}", IMAGE_TECH1_PNG_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, PNG_BYTES.length))
                .andExpect(content().bytes(PNG_BYTES));
    }

    @Test
    void technicianRequestingAnotherUsersImageReturns404() throws Exception {
        mockMvc.perform(get("/images/{id}", IMAGE_TECH2_JPEG_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Image " + IMAGE_TECH2_JPEG_ID + " not found"))
                .andExpect(jsonPath("$.path").value("/images/" + IMAGE_TECH2_JPEG_ID));
    }

    @Test
    void managerDownloadsAnyTechniciansImage() throws Exception {
        mockMvc.perform(get("/images/{id}", IMAGE_TECH2_JPEG_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerToken))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, TECH2_JPEG_BYTES.length))
                .andExpect(content().bytes(TECH2_JPEG_BYTES));
    }

    @Test
    void nonexistentImageReturns404ErrorResponse() throws Exception {
        UUID missingId = UUID.randomUUID();
        mockMvc.perform(get("/images/{id}", missingId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerToken))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Image " + missingId + " not found"))
                .andExpect(jsonPath("$.path").value("/images/" + missingId));
    }

    @Test
    void invalidUuidReturns400ErrorResponse() throws Exception {
        mockMvc.perform(get("/images/not-a-uuid")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.path").value("/images/not-a-uuid"));
    }

    @Test
    void missingFileOnDiskReturns404WithoutLeakingFilesystemPath() throws Exception {
        mockMvc.perform(get("/images/{id}", IMAGE_MISSING_FILE_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Image " + IMAGE_MISSING_FILE_ID + " not found"))
                .andExpect(jsonPath("$.message", not(containsString(tempDir.toString()))))
                .andExpect(jsonPath("$.message", not(containsString("missing-secret-dir"))))
                .andExpect(jsonPath("$.path").value("/images/" + IMAGE_MISSING_FILE_ID));
    }

    private void cleanUpTestRows() {
        jdbcClient.sql("DELETE FROM reports WHERE id IN (:id1, :id2, :id3, :id4)")
                .param("id1", REPORT_TECH1_JPEG_ID)
                .param("id2", REPORT_TECH1_PNG_ID)
                .param("id3", REPORT_TECH2_JPEG_ID)
                .param("id4", REPORT_MISSING_FILE_ID)
                .update();
        jdbcClient.sql("DELETE FROM images WHERE id IN (:id1, :id2, :id3, :id4)")
                .param("id1", IMAGE_TECH1_JPEG_ID)
                .param("id2", IMAGE_TECH1_PNG_ID)
                .param("id3", IMAGE_TECH2_JPEG_ID)
                .param("id4", IMAGE_MISSING_FILE_ID)
                .update();
        jdbcClient.sql("DELETE FROM users WHERE id = :id")
                .param("id", TECH2_ID)
                .update();
    }

    private void insertImage(UUID id, Path path, String contentType, long sizeBytes) {
        jdbcClient.sql("""
                INSERT INTO images (id, path, content_type, size_bytes)
                VALUES (:id, :path, :contentType, :sizeBytes)
                """)
                .param("id", id)
                .param("path", path.toString())
                .param("contentType", contentType)
                .param("sizeBytes", sizeBytes)
                .update();
    }

    private void insertPendingReport(UUID reportId, UUID userId, UUID imageId) {
        jdbcClient.sql("""
                INSERT INTO reports (id, machine_id, user_id, image_id, description, status)
                VALUES (:id, :machineId, :userId, :imageId, 'Test report', 'PENDING')
                """)
                .param("id", reportId)
                .param("machineId", MACHINE_ID)
                .param("userId", userId)
                .param("imageId", imageId)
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
