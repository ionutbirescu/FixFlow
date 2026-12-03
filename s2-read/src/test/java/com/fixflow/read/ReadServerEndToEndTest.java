package com.fixflow.read;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.event.KafkaTopics;
import com.fixflow.contracts.event.ReportCreatedEvent;
import com.fixflow.contracts.model.ReportStatus;
import com.fixflow.contracts.webhook.ReportReadyWebhook;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.kafka.KafkaContainer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full-stack S2 end-to-end integration test: Kafka {@code report.created} -> Mock AI -> PostgreSQL
 * {@code ai_reports} -> embedded HTTP S1 webhook -> S2 REST query endpoints.
 */
@Import({TestcontainersConfiguration.class, ReadServerEndToEndTest.KafkaTestConfig.class})
@ActiveProfiles("mock")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "fixflow.jwt.secret=" + ReadServerEndToEndTest.JWT_SECRET,
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.kafka.listener.auto-startup=true",
        "fixflow.kafka.retry-backoff-ms=100",
        "fixflow.s1.webhook-secret=" + ReadServerEndToEndTest.WEBHOOK_SECRET,
        "fixflow.s1.webhook-initial-backoff-ms=20"
})
class ReadServerEndToEndTest {

    static final String JWT_SECRET = "fixflow-e2e-jwt-secret-key-at-least-32-bytes";
    static final String WEBHOOK_SECRET = "e2e-webhook-secret";

    private static final UUID TECH1_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID HYDRAULIC_PRESS_02_ID = UUID.fromString("00000000-0000-4000-8000-000000000102");
    private static final byte[] JPEG_BYTES = new byte[]{
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46
    };

    private static HttpServer webhookServer;
    private static final AtomicReference<JdbcClient> JDBC_CLIENT_REF = new AtomicReference<>();
    private static final AtomicReference<ObjectMapper> OBJECT_MAPPER_REF = new AtomicReference<>();
    private static final AtomicInteger REMAINING_FAILURES = new AtomicInteger();
    private static final List<RecordedWebhook> RECORDED_WEBHOOKS = new CopyOnWriteArrayList<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class KafkaTestConfig {

        @Bean
        @ServiceConnection
        KafkaContainer kafkaContainer() {
            return new KafkaContainer("apache/kafka:4.3.2");
        }

        @Bean
        NewTopic reportCreatedTopic() {
            return TopicBuilder.name(KafkaTopics.REPORT_CREATED)
                    .partitions(KafkaTopics.REPORT_CREATED_PARTITIONS)
                    .replicas(1)
                    .build();
        }

        @Bean
        NewTopic reportCreatedDeadLetterTopic() {
            return TopicBuilder.name(KafkaTopics.REPORT_CREATED_DLT)
                    .partitions(KafkaTopics.REPORT_CREATED_PARTITIONS)
                    .replicas(1)
                    .build();
        }
    }

    @DynamicPropertySource
    static void registerWebhookProperties(DynamicPropertyRegistry registry) throws IOException {
        ensureWebhookServerStarted();
        registry.add("fixflow.s1.base-url", () -> "http://127.0.0.1:" + webhookServer.getAddress().getPort());
    }

    @TempDir
    Path tempDir;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private KafkaTemplate<Object, Object> kafkaTemplate;

    @Autowired
    private KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

    private final List<UUID> createdReportIds = new ArrayList<>();
    private final List<UUID> createdImageIds = new ArrayList<>();
    private String tech1Token;

    @BeforeEach
    void setUp() throws JOSEException {
        JDBC_CLIENT_REF.set(jdbcClient);
        OBJECT_MAPPER_REF.set(objectMapper);
        REMAINING_FAILURES.set(0);
        RECORDED_WEBHOOKS.clear();

        for (MessageListenerContainer container : kafkaListenerEndpointRegistry.getListenerContainers()) {
            ContainerTestUtils.waitForAssignment(container, KafkaTopics.REPORT_CREATED_PARTITIONS);
        }

        tech1Token = signJwt("tech1", TECH1_ID, "TECHNICIAN");
    }

    @AfterEach
    void cleanUpTestRows() {
        for (UUID reportId : createdReportIds) {
            jdbcClient.sql("DELETE FROM ai_reports WHERE report_id = :reportId")
                    .param("reportId", reportId)
                    .update();
            jdbcClient.sql("DELETE FROM reports WHERE id = :reportId")
                    .param("reportId", reportId)
                    .update();
        }
        for (UUID imageId : createdImageIds) {
            jdbcClient.sql("DELETE FROM images WHERE id = :imageId")
                    .param("imageId", imageId)
                    .update();
        }
        createdReportIds.clear();
        createdImageIds.clear();
        RECORDED_WEBHOOKS.clear();
        REMAINING_FAILURES.set(0);
    }

    @AfterAll
    static void stopWebhookServer() {
        if (webhookServer != null) {
            webhookServer.stop(0);
            webhookServer = null;
        }
        JDBC_CLIENT_REF.set(null);
        OBJECT_MAPPER_REF.set(null);
    }

    @Test
    void fullHappyPathKafkaToAiToPostgresToWebhookToRestQueries() throws Exception {
        String description = "Oil leak under hydraulic press";
        ReportCreatedEvent event = createPendingReportWithImage(description);

        kafkaTemplate.send(KafkaTopics.REPORT_CREATED, event.reportId().toString(), event).get(10, TimeUnit.SECONDS);

        RecordedWebhook callback = awaitWebhookForReport(event.reportId(), 204, Duration.ofSeconds(15));
        assertThat(callback.secret()).isEqualTo(WEBHOOK_SECRET);
        assertThat(callback.payload().status()).isEqualTo(ReportStatus.DONE);
        assertThat(callback.payload().error()).isNull();

        mockMvc.perform(get("/reports/{id}", event.reportId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(event.reportId().toString()))
                .andExpect(jsonPath("$.machineId").value(HYDRAULIC_PRESS_02_ID.toString()))
                .andExpect(jsonPath("$.userId").value(TECH1_ID.toString()))
                .andExpect(jsonPath("$.imageId").value(event.imageId().toString()))
                .andExpect(jsonPath("$.description").value(description))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.completedAt", notNullValue()))
                .andExpect(jsonPath("$.error").value(nullValue()))
                .andExpect(jsonPath("$.aiReport.id_image").value(event.imageId().toString()))
                .andExpect(jsonPath("$.aiReport.severity").value("HIGH"))
                .andExpect(jsonPath("$.aiReport.recommendations", not(empty())))
                .andExpect(jsonPath("$.aiReport.nextServiceDate", notNullValue()));

        mockMvc.perform(get("/reports")
                        .param("status", "DONE")
                        .param("machineId", HYDRAULIC_PRESS_02_ID.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id=='" + event.reportId() + "')].severity", hasItem("HIGH")));

        mockMvc.perform(get("/images/{id}", event.imageId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, JPEG_BYTES.length))
                .andExpect(content().bytes(JPEG_BYTES));
    }

    @Test
    void fullFailurePathMarksReportFailedWithoutPersistingAiReport() throws Exception {
        String description = "Motor sparks #fail";
        ReportCreatedEvent event = createPendingReportWithImage(description);

        kafkaTemplate.send(KafkaTopics.REPORT_CREATED, event.reportId().toString(), event).get(10, TimeUnit.SECONDS);

        RecordedWebhook callback = awaitWebhookForReport(event.reportId(), 204, Duration.ofSeconds(15));
        assertThat(callback.secret()).isEqualTo(WEBHOOK_SECRET);
        assertThat(callback.payload().status()).isEqualTo(ReportStatus.FAILED);
        assertThat(callback.payload().error()).contains("#fail");

        mockMvc.perform(get("/reports/{id}", event.reportId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(event.reportId().toString()))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.error", containsString("#fail")))
                .andExpect(jsonPath("$.aiReport").value(nullValue()))
                .andExpect(jsonPath("$.completedAt", notNullValue()));

        long aiReportCount = jdbcClient.sql("SELECT COUNT(*) FROM ai_reports WHERE report_id = :reportId")
                .param("reportId", event.reportId())
                .query(Long.class)
                .single();
        assertThat(aiReportCount).isZero();
    }

    @Test
    void transientWebhook503RetriesAndRecoversEndToEnd() throws Exception {
        REMAINING_FAILURES.set(1);
        ReportCreatedEvent event = createPendingReportWithImage("Oil leak on press seal");

        kafkaTemplate.send(KafkaTopics.REPORT_CREATED, event.reportId().toString(), event).get(10, TimeUnit.SECONDS);

        RecordedWebhook recovered = awaitWebhookForReport(event.reportId(), 204, Duration.ofSeconds(15));
        assertThat(recovered.payload().status()).isEqualTo(ReportStatus.DONE);

        List<RecordedWebhook> attemptsForReport = RECORDED_WEBHOOKS.stream()
                .filter(w -> w.payload() != null && event.reportId().equals(w.payload().reportId()))
                .toList();
        assertThat(attemptsForReport).extracting(RecordedWebhook::statusCode).containsExactly(503, 204);

        mockMvc.perform(get("/reports/{id}", event.reportId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tech1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.completedAt", notNullValue()))
                .andExpect(jsonPath("$.aiReport.id_image").value(event.imageId().toString()))
                .andExpect(jsonPath("$.aiReport.severity").value("HIGH"));
    }

    private ReportCreatedEvent createPendingReportWithImage(String description) throws IOException {
        UUID imageId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();
        createdImageIds.add(imageId);
        createdReportIds.add(reportId);

        Path imagePath = tempDir.resolve(imageId + ".jpg");
        Files.write(imagePath, JPEG_BYTES);

        jdbcClient.sql("""
                INSERT INTO images (id, path, content_type, size_bytes)
                VALUES (:id, :path, 'image/jpeg', :sizeBytes)
                """)
                .param("id", imageId)
                .param("path", imagePath.toString())
                .param("sizeBytes", JPEG_BYTES.length)
                .update();

        jdbcClient.sql("""
                INSERT INTO reports (id, machine_id, user_id, image_id, description, status)
                VALUES (:id, :machineId, :userId, :imageId, :description, 'PENDING')
                """)
                .param("id", reportId)
                .param("machineId", HYDRAULIC_PRESS_02_ID)
                .param("userId", TECH1_ID)
                .param("imageId", imageId)
                .param("description", description)
                .update();

        return new ReportCreatedEvent(
                reportId,
                imageId,
                HYDRAULIC_PRESS_02_ID,
                TECH1_ID,
                description,
                Instant.now());
    }

    private static RecordedWebhook awaitWebhookForReport(UUID reportId, int expectedStatus, Duration timeout)
            throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            for (RecordedWebhook webhook : RECORDED_WEBHOOKS) {
                if (webhook.payload() != null
                        && reportId.equals(webhook.payload().reportId())
                        && webhook.statusCode() == expectedStatus) {
                    return webhook;
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("Timed out waiting for webhook status=" + expectedStatus
                + " for reportId=" + reportId + "; recorded=" + RECORDED_WEBHOOKS);
    }

    private static synchronized void ensureWebhookServerStarted() throws IOException {
        if (webhookServer != null) {
            return;
        }
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext(ReportReadyWebhook.PATH, ReadServerEndToEndTest::handleWebhookRequest);
        server.start();
        webhookServer = server;
    }

    private static void handleWebhookRequest(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }

            byte[] body = exchange.getRequestBody().readAllBytes();
            String secret = exchange.getRequestHeaders().getFirst(ReportReadyWebhook.SECRET_HEADER);

            ObjectMapper mapper = OBJECT_MAPPER_REF.get();
            ReportReadyWebhook payload = mapper != null ? mapper.readValue(body, ReportReadyWebhook.class) : null;

            if (!WEBHOOK_SECRET.equals(secret)) {
                RECORDED_WEBHOOKS.add(new RecordedWebhook(secret, payload, 401));
                exchange.sendResponseHeaders(401, -1);
                return;
            }

            if (REMAINING_FAILURES.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0) {
                RECORDED_WEBHOOKS.add(new RecordedWebhook(secret, payload, 503));
                exchange.sendResponseHeaders(503, -1);
                return;
            }

            JdbcClient jdbc = JDBC_CLIENT_REF.get();
            if (jdbc == null || payload == null) {
                RECORDED_WEBHOOKS.add(new RecordedWebhook(secret, payload, 500));
                exchange.sendResponseHeaders(500, -1);
                return;
            }

            String error = payload.status() == ReportStatus.FAILED ? payload.error() : null;
            jdbc.sql("""
                    UPDATE reports
                    SET status = :status,
                        completed_at = now(),
                        error = :error
                    WHERE id = :id
                      AND status = 'PENDING'
                    """)
                    .param("status", payload.status().name())
                    .param("error", error)
                    .param("id", payload.reportId())
                    .update();

            RECORDED_WEBHOOKS.add(new RecordedWebhook(secret, payload, 204));
            exchange.sendResponseHeaders(204, -1);
        } catch (Exception ex) {
            exchange.sendResponseHeaders(500, -1);
        }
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

    private record RecordedWebhook(String secret, ReportReadyWebhook payload, int statusCode) {
    }
}
