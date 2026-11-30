package com.fixflow.write;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.event.KafkaTopics;
import com.fixflow.contracts.webhook.ReportReadyWebhook;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.kafka.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * S1's whole part of the flow, through the real Tomcat, PostgreSQL and Kafka: log in, upload a photo, see the
 * saved file and the {@code PENDING} row, read the {@code report.created} message, then play S2 and call the
 * webhook, and see the report {@code DONE}.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UploadFlowEndToEndTest {

    private static final String PRESS = "00000000-0000-4000-8000-000000000102";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private KafkaConnectionDetails kafka;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void uploadThenRowThenKafkaMessageThenWebhook() throws Exception {
        RestClient s1 = RestClient.create("http://localhost:" + port);

        // 1. Log in as the seeded technician
        JsonNode login = objectMapper.readTree(s1.post().uri("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"username\":\"tech1\",\"password\":\"fixflow\"}")
                .retrieve().body(String.class));
        assertThat(login.get("role").asText()).isEqualTo("TECHNICIAN");
        String bearer = "Bearer " + login.get("token").asText();

        // 2. Upload a photo: 202 with the report's ID
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("image", new ByteArrayResource(TestImages.JPEG) {
            @Override
            public String getFilename() {
                return "press.jpg";
            }
        });
        form.add("machineId", PRESS);
        form.add("description", "Oil leak under the main cylinder");
        ResponseEntity<String> upload = s1.post().uri("/reports")
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .retrieve().toEntity(String.class);
        assertThat(upload.getStatusCode().value()).isEqualTo(202);
        String reportId = objectMapper.readTree(upload.getBody()).get("reportId").asText();

        // 3. The rows and the file are there, and the report is PENDING
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT r.status, r.user_id, r.machine_id, r.description, r.completed_at, i.id AS image_id, i.path, i.content_type
                FROM reports r JOIN images i ON i.id = r.image_id WHERE r.id = ?::uuid
                """, reportId);
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("user_id")).hasToString("00000000-0000-4000-8000-000000000001");
        assertThat(row.get("machine_id")).hasToString(PRESS);
        assertThat(row.get("completed_at")).isNull();
        assertThat(row.get("content_type")).isEqualTo("image/jpeg");
        assertThat(Files.readAllBytes(Path.of((String) row.get("path")))).isEqualTo(TestImages.JPEG);

        // 4. report.created is on Kafka, keyed by the report's ID
        JsonNode event = objectMapper.readTree(consume(reportId).value());
        assertThat(event.get("reportId").asText()).isEqualTo(reportId);
        assertThat(event.get("imageId").asText()).isEqualTo(row.get("image_id").toString());
        assertThat(event.get("machineId").asText()).isEqualTo(PRESS);
        assertThat(event.get("userId").asText()).isEqualTo("00000000-0000-4000-8000-000000000001");
        assertThat(event.get("description").asText()).isEqualTo("Oil leak under the main cylinder");

        // 5. S2 is done with the AI and calls the webhook: the report is DONE
        ResponseEntity<Void> webhook = s1.post().uri(ReportReadyWebhook.PATH)
                .header(ReportReadyWebhook.SECRET_HEADER, "test-webhook-secret")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"reportId\":\"" + reportId + "\",\"status\":\"DONE\"}")
                .retrieve().toBodilessEntity();
        assertThat(webhook.getStatusCode().value()).isEqualTo(204);
        Map<String, Object> done = jdbc.queryForMap("SELECT status, completed_at FROM reports WHERE id = ?::uuid", reportId);
        assertThat(done.get("status")).isEqualTo("DONE");
        assertThat(done.get("completed_at")).isNotNull();
    }

    @Test
    void theHealthCheckIsOpen() {
        String health = RestClient.create("http://localhost:" + port).get().uri("/actuator/health")
                .retrieve().body(String.class);
        assertThat(health).isEqualTo("{\"status\":\"UP\"}");
    }

    private ConsumerRecord<String, String> consume(String key) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()),
                ConsumerConfig.GROUP_ID_CONFIG, "e2e-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            consumer.subscribe(List.of(KafkaTopics.REPORT_CREATED));
            Instant deadline = Instant.now().plusSeconds(20);
            while (Instant.now().isBefore(deadline)) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (key.equals(record.key())) {
                        return record;
                    }
                }
            }
        }
        return fail("No report.created message with key " + key);
    }
}
