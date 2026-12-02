package com.fixflow.mcp.tool;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

@Repository
public class ReportQueryRepository {

    private final JdbcClient jdbcClient;

    public ReportQueryRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<OpenReportSummary> findOpenByMachineId(UUID machineId) {
        String sql = """
                SELECT id, machine_id, description, created_at
                FROM reports
                WHERE machine_id = :machineId
                  AND status = 'PENDING'
                ORDER BY created_at DESC
                """;
        return jdbcClient.sql(sql)
                .param("machineId", machineId)
                .query(ReportQueryRepository::mapRow)
                .list();
    }

    private static OpenReportSummary mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new OpenReportSummary(
                rs.getObject("id", UUID.class),
                rs.getObject("machine_id", UUID.class),
                rs.getString("description"),
                rs.getTimestamp("created_at").toInstant()
        );
    }
}
