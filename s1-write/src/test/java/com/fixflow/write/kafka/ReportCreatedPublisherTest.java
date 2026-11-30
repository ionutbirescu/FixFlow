package com.fixflow.write.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.event.KafkaTopics;
import com.fixflow.write.TestImages;
import com.fixflow.write.TestcontainersConfiguration;
import com.fixflow.write.image.ImageType;
import com.fixflow.write.report.NewReport;
import com.fixflow.write.report.ReportEntity;
import com.fixflow.write.report.ReportRepository;
import com.fixflow.write.report.ReportService;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.kafka.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/** An upload ends up as a {@code report.created} message on the real broker, in the contract's JSON shape. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ReportCreatedPublisherTest {

    private static final UUID TECH1 = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID PRESS = UUID.fromString("00000000-0000-4000-8000-000000000102");

    @Autowired
    private ReportService reportService;

    @Autowired
    private ReportRepository reports;

    @Autowired
    private KafkaConnectionDetails kafka;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void createsBothTopicsWith3Partitions() throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of("bootstrap.servers", String.join(",", kafka.getBootstrapServers())))) {
            Map<String, TopicDescription> topics = admin.describeTopics(
                    List.of(KafkaTopics.REPORT_CREATED, KafkaTopics.REPORT_CREATED_DLT)).allTopicNames().get();
            assertThat(topics.get(KafkaTopics.REPORT_CREATED).partitions()).hasSize(3);
            assertThat(topics.get(KafkaTopics.REPORT_CREATED_DLT).partitions()).hasSize(3);
        }
    }

    @Test
    void publishesTheEventKeyedByReportId() throws Exception {
        UUID reportId = reportService.create(new NewReport(TECH1, PRESS, "Oil leak under the press",
                new MockMultipartFile("image", "leak.png", "image/png", TestImages.PNG), ImageType.PNG));
        ReportEntity report = reports.findById(reportId).orElseThrow();

        ConsumerRecord<String, String> record = consume(reportId.toString());

        JsonNode event = objectMapper.readTree(record.value());
        assertThat(event.properties()).extracting(Map.Entry::getKey)
                .containsExactlyInAnyOrder("reportId", "imageId", "machineId", "userId", "description", "createdAt");
        assertThat(event.get("reportId").asText()).isEqualTo(reportId.toString());
        assertThat(event.get("imageId").asText()).isEqualTo(report.getImageId().toString());
        assertThat(event.get("machineId").asText()).isEqualTo(PRESS.toString());
        assertThat(event.get("userId").asText()).isEqualTo(TECH1.toString());
        assertThat(event.get("description").asText()).isEqualTo("Oil leak under the press");
        // ISO-8601 UTC string, e.g. 2026-11-22T14:05:00Z
        assertThat(event.get("createdAt").isTextual()).isTrue();
        assertThat(Instant.parse(event.get("createdAt").asText())).isEqualTo(report.getCreatedAt());
    }

    /** Reads {@code report.created} from the start until the record with this key shows up. */
    private ConsumerRecord<String, String> consume(String key) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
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
