package com.fixflow.read.report;

import com.fixflow.contracts.ai.AiReportResult;
import com.fixflow.contracts.api.PageResponse;
import com.fixflow.contracts.api.ReportDetailDto;
import com.fixflow.contracts.api.ReportSummaryDto;
import com.fixflow.contracts.model.ReportStatus;
import com.fixflow.contracts.model.Severity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only {@link JdbcClient} queries for {@code reports} joined with {@code ai_reports}.
 */
@Repository
public class ReportQueryRepository {

    private final JdbcClient jdbcClient;

    public ReportQueryRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public PageResponse<ReportSummaryDto> findReports(ReportFilter filter) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        Map<String, Object> params = new LinkedHashMap<>();

        if (filter.userId() != null) {
            where.append(" AND r.user_id = :userId");
            params.put("userId", filter.userId());
        }
        if (filter.status() != null) {
            where.append(" AND r.status = :status");
            params.put("status", filter.status().name());
        }
        if (filter.machineId() != null) {
            where.append(" AND r.machine_id = :machineId");
            params.put("machineId", filter.machineId());
        }
        if (filter.from() != null) {
            where.append(" AND r.created_at >= :from");
            params.put("from", Timestamp.from(filter.from()));
        }
        if (filter.to() != null) {
            where.append(" AND r.created_at < :to");
            params.put("to", Timestamp.from(filter.to()));
        }

        String countSql = "SELECT COUNT(*) FROM reports r" + where;
        long totalElements = jdbcClient.sql(countSql)
                .params(params)
                .query(Long.class)
                .single();

        if (totalElements == 0) {
            return new PageResponse<>(List.of(), filter.page(), filter.size(), 0L, 0);
        }

        int totalPages = (int) ((totalElements + filter.size() - 1) / filter.size());
        long offset = (long) filter.page() * filter.size();

        String selectSql = """
                SELECT r.id,
                       r.machine_id,
                       r.user_id,
                       r.description,
                       r.status,
                       ar.severity,
                       r.created_at,
                       r.completed_at
                FROM reports r
                LEFT JOIN ai_reports ar ON ar.report_id = r.id
                """ + where + """
                
                ORDER BY r.created_at DESC
                LIMIT :limit OFFSET :offset
                """;

        Map<String, Object> dataParams = new LinkedHashMap<>(params);
        dataParams.put("limit", filter.size());
        dataParams.put("offset", offset);

        List<ReportSummaryDto> content = jdbcClient.sql(selectSql)
                .params(dataParams)
                .query(ReportQueryRepository::mapSummaryRow)
                .list();

        return new PageResponse<>(content, filter.page(), filter.size(), totalElements, totalPages);
    }

    public Optional<ReportDetailDto> findById(UUID id) {
        String sql = """
                SELECT r.id,
                       r.machine_id,
                       r.user_id,
                       r.image_id,
                       r.description,
                       r.status,
                       r.error,
                       r.created_at,
                       r.completed_at,
                       ar.id               AS ai_report_id,
                       ar.report           AS ai_report,
                       ar.severity         AS ai_severity,
                       ar.recommendations  AS ai_recommendations,
                       ar.next_service_date AS ai_next_service_date
                FROM reports r
                LEFT JOIN ai_reports ar ON ar.report_id = r.id
                WHERE r.id = :id
                """;

        return jdbcClient.sql(sql)
                .param("id", id)
                .query(ReportQueryRepository::mapDetailRow)
                .optional();
    }

    private static ReportSummaryDto mapSummaryRow(ResultSet rs, int rowNum) throws SQLException {
        ReportStatus status = ReportStatus.valueOf(rs.getString("status"));
        String rawSeverity = rs.getString("severity");
        Severity severity = (status == ReportStatus.DONE && rawSeverity != null)
                ? Severity.valueOf(rawSeverity)
                : null;
        Instant completedAt = status == ReportStatus.PENDING ? null : toInstant(rs.getTimestamp("completed_at"));

        return new ReportSummaryDto(
                rs.getObject("id", UUID.class),
                rs.getObject("machine_id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getString("description"),
                status,
                severity,
                toInstant(rs.getTimestamp("created_at")),
                completedAt
        );
    }

    private static ReportDetailDto mapDetailRow(ResultSet rs, int rowNum) throws SQLException {
        UUID imageId = rs.getObject("image_id", UUID.class);
        ReportStatus status = ReportStatus.valueOf(rs.getString("status"));
        Instant completedAt = status == ReportStatus.PENDING ? null : toInstant(rs.getTimestamp("completed_at"));
        String error = status == ReportStatus.FAILED ? rs.getString("error") : null;

        AiReportResult aiReport = null;
        if (status == ReportStatus.DONE && rs.getObject("ai_report_id", UUID.class) != null) {
            aiReport = new AiReportResult(
                    imageId,
                    rs.getString("ai_report"),
                    Severity.valueOf(rs.getString("ai_severity")),
                    toStringList(rs.getArray("ai_recommendations")),
                    toLocalDate(rs.getDate("ai_next_service_date"))
            );
        }

        return new ReportDetailDto(
                rs.getObject("id", UUID.class),
                rs.getObject("machine_id", UUID.class),
                rs.getObject("user_id", UUID.class),
                imageId,
                rs.getString("description"),
                status,
                toInstant(rs.getTimestamp("created_at")),
                completedAt,
                error,
                aiReport
        );
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static LocalDate toLocalDate(Date date) {
        return date == null ? null : date.toLocalDate();
    }

    private static List<String> toStringList(Array sqlArray) throws SQLException {
        if (sqlArray == null) {
            return List.of();
        }
        try {
            Object raw = sqlArray.getArray();
            if (raw instanceof String[] strings) {
                return List.of(strings);
            }
            if (raw instanceof Object[] objects) {
                return Arrays.stream(objects)
                        .map(obj -> obj == null ? "" : obj.toString())
                        .toList();
            }
            return List.of();
        } finally {
            sqlArray.free();
        }
    }

    public record ReportFilter(
            ReportStatus status,
            UUID machineId,
            Instant from,
            Instant to,
            UUID userId,
            int page,
            int size) {
    }
}
