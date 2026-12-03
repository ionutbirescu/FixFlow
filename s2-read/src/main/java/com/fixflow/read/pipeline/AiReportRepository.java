package com.fixflow.read.pipeline;

import com.fixflow.contracts.ai.AiReportResult;
import com.fixflow.contracts.model.ReportStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Persists and queries {@link AiReportResult} entries in {@code ai_reports} and reads report status
 * from {@code reports}.
 */
@Repository
public class AiReportRepository {

    private static final Logger log = LoggerFactory.getLogger(AiReportRepository.class);

    private final JdbcClient jdbcClient;

    public AiReportRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Optional<ReportStatus> findReportStatus(UUID reportId) {
        Objects.requireNonNull(reportId, "reportId must not be null");

        return jdbcClient.sql("SELECT status FROM reports WHERE id = :reportId")
                .param("reportId", reportId)
                .query(String.class)
                .optional()
                .map(ReportStatus::valueOf);
    }

    public boolean existsByReportId(UUID reportId) {
        Objects.requireNonNull(reportId, "reportId must not be null");

        return Boolean.TRUE.equals(
                jdbcClient.sql("SELECT EXISTS(SELECT 1 FROM ai_reports WHERE report_id = :reportId)")
                        .param("reportId", reportId)
                        .query(Boolean.class)
                        .single());
    }

    public boolean insertIfAbsent(UUID reportId, AiReportResult result) {
        try {
            insert(reportId, result);
            return true;
        } catch (DuplicateKeyException ex) {
            log.info("AI report already exists for reportId={}, skipping duplicate insert", reportId);
            return false;
        }
    }

    public void insert(UUID reportId, AiReportResult result) {
        Objects.requireNonNull(reportId, "reportId must not be null");
        Objects.requireNonNull(result, "result must not be null");

        jdbcClient.sql("""
                INSERT INTO ai_reports (report_id, report, severity, recommendations, next_service_date)
                VALUES (:reportId, :report, :severity, :recommendations, :nextServiceDate)
                """)
                .param("reportId", reportId)
                .param("report", result.report())
                .param("severity", result.severity().name())
                .param("recommendations", result.recommendations().toArray(String[]::new))
                .param("nextServiceDate", result.nextServiceDate())
                .update();
    }
}
