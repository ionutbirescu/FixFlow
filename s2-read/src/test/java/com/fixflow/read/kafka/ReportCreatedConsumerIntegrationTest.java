package com.fixflow.read.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.event.KafkaTopics;
import com.fixflow.contracts.event.ReportCreatedEvent;
import com.fixflow.read.TestcontainersConfiguration;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.kafka.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(OutputCaptureExtension.class)
@Import({TestcontainersConfiguration.class, ReportCreatedConsumerIntegrationTest.KafkaTestConfig.class})
@ActiveProfiles("mock")
@SpringBootTest(properties = {
        "fixflow.jwt.secret=test-jwt-secret-key-at-least-32-bytes-long",
        "spring.kafka.listener.auto-startup=true",
        "fixflow.kafka.retry-backoff-ms=100"
})
class ReportCreatedConsumerIntegrationTest {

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

    @MockitoBean
    private ReportCreatedHandler reportCreatedHandler;

    @Autowired
    private KafkaTemplate<Object, Object> kafkaTemplate;

    @Autowired
    private KafkaConnectionDetails kafkaConnectionDetails;

    @Autowired
    private KafkaListenerEndpointRegistry kafkaListenerEndpointRegistry;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void waitForListenerAssignment() {
        for (MessageListenerContainer container : kafkaListenerEndpointRegistry.getListenerContainers()) {
            ContainerTestUtils.waitForAssignment(container, KafkaTopics.REPORT_CREATED_PARTITIONS);
        }
    }

    @Test
    void happyPathInvokesHandlerOnceAndPublishesNothingToDlt() throws Exception {
        ReportCreatedEvent event = sampleEvent("Oil leak on hydraulic press");
        CountDownLatch handled = new CountDownLatch(1);
        doAnswer(invocation -> {
            handled.countDown();
            return null;
        }).when(reportCreatedHandler).handle(any());

        kafkaTemplate.send(KafkaTopics.REPORT_CREATED, event.reportId().toString(), event).get(10, TimeUnit.SECONDS);

        assertThat(handled.await(15, TimeUnit.SECONDS)).isTrue();
        verify(reportCreatedHandler, times(1)).handle(event);
        assertThat(pollDltForKey(event.reportId().toString(), Duration.ofMillis(600))).isEmpty();
    }

    @Test
    void transientFailureRecoversOnThirdAttemptWithoutDlt() throws Exception {
        ReportCreatedEvent event = sampleEvent("Vibration on spindle bearing");
        CountDownLatch recovered = new CountDownLatch(1);
        AtomicInteger attempts = new AtomicInteger();
        doAnswer(invocation -> {
            if (attempts.incrementAndGet() <= 2) {
                throw new RuntimeException("Transient failure #" + attempts.get());
            }
            recovered.countDown();
            return null;
        }).when(reportCreatedHandler).handle(any());

        kafkaTemplate.send(KafkaTopics.REPORT_CREATED, event.reportId().toString(), event).get(10, TimeUnit.SECONDS);

        assertThat(recovered.await(15, TimeUnit.SECONDS)).isTrue();
        verify(reportCreatedHandler, times(3)).handle(event);
        assertThat(pollDltForKey(event.reportId().toString(), Duration.ofMillis(600))).isEmpty();
    }

    @Test
    void permanentFailureRoutesToDltAfterThreeRetries(CapturedOutput output) throws Exception {
        ReportCreatedEvent event = sampleEvent("Broken coolant hose");
        doThrow(new RuntimeException("Permanent downstream failure"))
                .when(reportCreatedHandler).handle(any());

        kafkaTemplate.send(KafkaTopics.REPORT_CREATED, event.reportId().toString(), event).get(10, TimeUnit.SECONDS);

        Optional<ConsumerRecord<String, String>> dltRecord =
                pollDltForKey(event.reportId().toString(), Duration.ofSeconds(15));
        assertThat(dltRecord).isPresent();
        verify(reportCreatedHandler, times(4)).handle(event);

        ReportCreatedEvent dltPayload = objectMapper.readValue(dltRecord.get().value(), ReportCreatedEvent.class);
        assertThat(dltRecord.get().key()).isEqualTo(event.reportId().toString());
        assertThat(dltPayload).isEqualTo(event);

        String dltLogLine = awaitDltLogLine(output, event.reportId().toString(), Duration.ofSeconds(15));
        assertThat(dltLogLine)
                .contains("ERROR")
                .contains("key=" + event.reportId())
                .contains("originalTopic=" + KafkaTopics.REPORT_CREATED)
                .contains("Permanent downstream failure")
                .contains("Broken coolant hose");
    }

    @Test
    void poisonPillMalformedJsonIsRoutedToDltAndLogged(CapturedOutput output) throws Exception {
        String poisonKey = UUID.randomUUID().toString();
        String poisonPayload = "{not-valid-json";

        Map<String, Object> producerProps = Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafkaConnectionDetails.getBootstrapServers()),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(producerProps)) {
            producer.send(new ProducerRecord<>(KafkaTopics.REPORT_CREATED, poisonKey, poisonPayload))
                    .get(10, TimeUnit.SECONDS);
        }

        String dltLogLine = awaitDltLogLine(output, poisonKey, Duration.ofSeconds(15));
        assertThat(dltLogLine)
                .contains("ERROR")
                .contains("key=" + poisonKey)
                .contains("originalTopic=" + KafkaTopics.REPORT_CREATED)
                .contains("DeserializationException")
                .contains(poisonPayload);
        verifyNoInteractions(reportCreatedHandler);
    }

    private String awaitDltLogLine(CapturedOutput output, String key, Duration timeout) throws InterruptedException {
        String keyMarker = "key=" + key;
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            Optional<String> match = output.getAll().lines()
                    .filter(line -> line.contains("Dead-lettered message consumed:") && line.contains(keyMarker))
                    .findFirst();
            if (match.isPresent()) {
                return match.get();
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Timed out waiting for DLT log line for key=" + key + "\nCaptured:\n" + output.getAll());
    }

    private ReportCreatedEvent sampleEvent(String description) {
        return new ReportCreatedEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                description,
                Instant.parse("2026-12-03T10:15:30Z"));
    }

    private Optional<ConsumerRecord<String, String>> pollDltForKey(String key, Duration timeout) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafkaConnectionDetails.getBootstrapServers()),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-verifier-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            consumer.subscribe(List.of(KafkaTopics.REPORT_CREATED_DLT));
            Instant deadline = Instant.now().plus(timeout);
            while (Instant.now().isBefore(deadline)) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(150))) {
                    if (key.equals(record.key())) {
                        return Optional.of(record);
                    }
                }
            }
        }
        return Optional.empty();
    }
}
