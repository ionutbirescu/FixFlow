package com.fixflow.read.pipeline;

import com.fixflow.contracts.ai.AiReportResult;
import com.fixflow.contracts.ai.AiReportService;
import com.fixflow.contracts.event.ReportCreatedEvent;
import com.fixflow.contracts.model.ReportStatus;
import com.fixflow.contracts.model.Severity;
import com.fixflow.contracts.webhook.ReportReadyWebhook;
import com.fixflow.read.TestcontainersConfiguration;
import com.fixflow.read.kafka.ReportCreatedHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.client.RestClientException;

import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("mock")
@SpringBootTest(properties = {
        "fixflow.jwt.secret=test-jwt-secret-key-at-least-32-bytes-long",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration"
})
class ReportProcessingPipelineIntegrationTest {

    private static final UUID TECH1_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID CNC_LATHE_ID = UUID.fromString("00000000-0000-4000-8000-000000000101");

    @Autowired
    private ReportProcessingPipeline pipeline;

    @Autowired
    private AiReportRepository aiReportRepository;

    @Autowired
    private ReportCreatedHandler reportCreatedHandler;

    @Autowired
    private JdbcClient jdbcClient;

    @MockitoSpyBean
    private AiReportService aiReportService;

    @MockitoBean
    private S1WebhookClient s1WebhookClient;

    private final List<UUID> createdReportIds = new ArrayList<>();
    private final List<UUID> createdImageIds = new ArrayList<>();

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
    }

    @Test
    void happyPathPersistsAiReportAndNotifiesS1Done() {
        assertThat(reportCreatedHandler).isSameAs(pipeline);

        ReportCreatedEvent event = insertPendingReport("Oil leak under press");
        LocalDate expectedMinDate = LocalDate.now(ZoneOffset.UTC).plusDays(7);

        pipeline.handle(event);

        LocalDate expectedMaxDate = LocalDate.now(ZoneOffset.UTC).plusDays(7);

        List<PersistedAiReport> rows = jdbcClient.sql("""
                SELECT report, severity, recommendations, next_service_date
                FROM ai_reports
                WHERE report_id = :reportId
                """)
                .param("reportId", event.reportId())
                .query((rs, rowNum) -> new PersistedAiReport(
                        rs.getString("report"),
                        rs.getString("severity"),
                        readTextArray(rs.getArray("recommendations")),
                        rs.getDate("next_service_date").toLocalDate()))
                .list();

        assertThat(rows).hasSize(1);
        PersistedAiReport persisted = rows.getFirst();
        assertThat(persisted.severity()).isEqualTo("HIGH");
        assertThat(persisted.report()).contains("Oil leak under press");
        assertThat(persisted.recommendations()).isNotEmpty();
        assertThat(persisted.nextServiceDate()).isBetween(expectedMinDate, expectedMaxDate);

        verify(s1WebhookClient).notifyReportReady(ReportReadyWebhook.done(event.reportId()));
    }

    @Test
    void aiReportExceptionSkipsInsertNotifiesFailedAndCompletesNormally() {
        ReportCreatedEvent event = insertPendingReport("Smoke #fail");

        pipeline.handle(event);

        long aiReportCount = jdbcClient.sql("SELECT COUNT(*) FROM ai_reports WHERE report_id = :reportId")
                .param("reportId", event.reportId())
                .query(Long.class)
                .single();
        assertThat(aiReportCount).isZero();

        ArgumentCaptor<ReportReadyWebhook> webhookCaptor = ArgumentCaptor.forClass(ReportReadyWebhook.class);
        verify(s1WebhookClient).notifyReportReady(webhookCaptor.capture());
        ReportReadyWebhook sent = webhookCaptor.getValue();
        assertThat(sent.reportId()).isEqualTo(event.reportId());
        assertThat(sent.status()).isEqualTo(ReportStatus.FAILED);
        assertThat(sent.error()).contains("#fail");
    }

    @Test
    void webhookFailurePropagatesException() {
        ReportCreatedEvent event = insertPendingReport("Oil leak under press");
        doThrow(new RestClientException("S1 webhook unreachable"))
                .when(s1WebhookClient)
                .notifyReportReady(any());

        assertThatThrownBy(() -> pipeline.handle(event))
                .isInstanceOf(RestClientException.class)
                .hasMessageContaining("S1 webhook unreachable");
    }

    @Test
    void duplicateAfterCompletionSkipsAiAndWebhook() {
        ReportCreatedEvent event = insertPendingReport("Oil leak under press");
        pipeline.handle(event);

        jdbcClient.sql("""
                UPDATE reports
                SET status = 'DONE', completed_at = now()
                WHERE id = :reportId
                """)
                .param("reportId", event.reportId())
                .update();

        pipeline.handle(event);

        verify(aiReportService, times(1))
                .generate(event.reportId(), event.imageId(), event.machineId(), event.description());
        verify(s1WebhookClient, times(1))
                .notifyReportReady(ReportReadyWebhook.done(event.reportId()));
        assertThat(countAiReports(event.reportId())).isEqualTo(1L);
    }

    @Test
    void webhookRetryRecoverySkipsAiAndRetriesWebhook() {
        ReportCreatedEvent event = insertPendingReport("Oil leak under press");
        doThrow(new RestClientException("S1 webhook unreachable"))
                .doNothing()
                .when(s1WebhookClient)
                .notifyReportReady(any());

        assertThatThrownBy(() -> pipeline.handle(event))
                .isInstanceOf(RestClientException.class)
                .hasMessageContaining("S1 webhook unreachable");

        pipeline.handle(event);

        verify(aiReportService, times(1))
                .generate(event.reportId(), event.imageId(), event.machineId(), event.description());
        verify(s1WebhookClient, times(2))
                .notifyReportReady(ReportReadyWebhook.done(event.reportId()));
        assertThat(countAiReports(event.reportId())).isEqualTo(1L);
    }

    @Test
    void insertIfAbsentGuardsAgainstUniqueConstraintRace() {
        ReportCreatedEvent event = insertPendingReport("Oil leak under press");
        AiReportResult result = new AiReportResult(
                event.imageId(),
                "Seal wear observed under press",
                Severity.HIGH,
                List.of("Replace hydraulic seal"),
                LocalDate.now(ZoneOffset.UTC).plusDays(7));

        assertThat(aiReportRepository.insertIfAbsent(event.reportId(), result)).isTrue();
        assertThat(aiReportRepository.insertIfAbsent(event.reportId(), result)).isFalse();
        assertThat(countAiReports(event.reportId())).isEqualTo(1L);
    }

    private long countAiReports(UUID reportId) {
        return jdbcClient.sql("SELECT COUNT(*) FROM ai_reports WHERE report_id = :reportId")
                .param("reportId", reportId)
                .query(Long.class)
                .single();
    }

    private ReportCreatedEvent insertPendingReport(String description) {
        UUID imageId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();
        createdImageIds.add(imageId);
        createdReportIds.add(reportId);

        jdbcClient.sql("""
                INSERT INTO images (id, path, content_type, size_bytes)
                VALUES (:id, :path, 'image/jpeg', 2048)
                """)
                .param("id", imageId)
                .param("path", "/data/images/" + imageId + ".jpg")
                .update();

        jdbcClient.sql("""
                INSERT INTO reports (id, machine_id, user_id, image_id, description, status)
                VALUES (:id, :machineId, :userId, :imageId, :description, 'PENDING')
                """)
                .param("id", reportId)
                .param("machineId", CNC_LATHE_ID)
                .param("userId", TECH1_ID)
                .param("imageId", imageId)
                .param("description", description)
                .update();

        return new ReportCreatedEvent(
                reportId,
                imageId,
                CNC_LATHE_ID,
                TECH1_ID,
                description,
                Instant.now());
    }

    private static List<String> readTextArray(Array sqlArray) throws SQLException {
        if (sqlArray == null) {
            return List.of();
        }
        try {
            return List.of((String[]) sqlArray.getArray());
        } finally {
            sqlArray.free();
        }
    }

    private record PersistedAiReport(
            String report,
            String severity,
            List<String> recommendations,
            LocalDate nextServiceDate) {
    }
}
