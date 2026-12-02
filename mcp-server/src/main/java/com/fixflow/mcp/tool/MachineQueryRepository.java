package com.fixflow.mcp.tool;

import com.fixflow.contracts.api.MachineDto;
import com.fixflow.contracts.api.MaintenanceEventDto;
import com.fixflow.contracts.model.MaintenanceType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class MachineQueryRepository {

    private final JdbcClient jdbcClient;

    public MachineQueryRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Optional<MachineDto> findById(UUID id) {
        String sql = """
                SELECT id, name, model, location, installed_at, service_interval_days
                FROM machines
                WHERE id = :id
                """;
        return jdbcClient.sql(sql)
                .param("id", id)
                .query(MachineQueryRepository::mapMachineRow)
                .optional();
    }

    public List<MaintenanceEventDto> findHistoryByMachineId(UUID machineId, int limit) {
        String sql = """
                SELECT id, machine_id, performed_at, type, description, performed_by
                FROM maintenance_events
                WHERE machine_id = :machineId
                ORDER BY performed_at DESC, id DESC
                LIMIT :limit
                """;
        return jdbcClient.sql(sql)
                .param("machineId", machineId)
                .param("limit", limit)
                .query(MachineQueryRepository::mapMaintenanceEventRow)
                .list();
    }

    public Optional<MaintenanceScheduleResult> findMaintenanceSchedule(UUID machineId) {
        Optional<MachineDto> machine = findById(machineId);
        if (machine.isEmpty()) {
            return Optional.empty();
        }

        String sql = """
                SELECT performed_at
                FROM maintenance_events
                WHERE machine_id = :machineId
                  AND type = 'PREVENTIVE'
                ORDER BY performed_at DESC
                LIMIT 1
                """;
        Optional<Instant> lastPreventiveServiceAt = jdbcClient.sql(sql)
                .param("machineId", machineId)
                .query((rs, rowNum) -> rs.getTimestamp("performed_at").toInstant())
                .optional();

        MachineDto machineDto = machine.get();
        LocalDate baseline = lastPreventiveServiceAt
                .map(instant -> instant.atZone(ZoneOffset.UTC).toLocalDate())
                .orElse(machineDto.installedAt());
        LocalDate nextServiceDueDate = baseline.plusDays(machineDto.serviceIntervalDays());
        long daysUntilDue = ChronoUnit.DAYS.between(LocalDate.now(ZoneOffset.UTC), nextServiceDueDate);

        return Optional.of(new MaintenanceScheduleResult(
                machineId,
                lastPreventiveServiceAt.orElse(null),
                machineDto.serviceIntervalDays(),
                nextServiceDueDate,
                daysUntilDue));
    }

    private static MachineDto mapMachineRow(ResultSet rs, int rowNum) throws SQLException {
        return new MachineDto(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString("model"),
                rs.getString("location"),
                rs.getDate("installed_at").toLocalDate(),
                rs.getInt("service_interval_days")
        );
    }

    private static MaintenanceEventDto mapMaintenanceEventRow(ResultSet rs, int rowNum) throws SQLException {
        return new MaintenanceEventDto(
                rs.getObject("id", UUID.class),
                rs.getObject("machine_id", UUID.class),
                rs.getTimestamp("performed_at").toInstant(),
                MaintenanceType.valueOf(rs.getString("type")),
                rs.getString("description"),
                rs.getString("performed_by")
        );
    }
}
