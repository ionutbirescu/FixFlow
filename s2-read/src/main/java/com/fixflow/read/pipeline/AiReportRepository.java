package com.fixflow.read.pipeline;

import com.fixflow.contracts.ai.AiReportResult;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.UUID;

/**
 * Persists generated {@link AiReportResult} entries into {@code ai_reports}.
 */
@Repository
public class AiReportRepository {

    private final JdbcClient jdbcClient;

    public AiReportRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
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
