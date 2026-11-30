package com.fixflow.read.machine;

import com.fixflow.contracts.api.MachineDto;
import com.fixflow.contracts.api.MaintenanceEventDto;
import com.fixflow.contracts.model.MaintenanceType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

/**
 * Read-only {@link JdbcClient} queries for {@code machines} and {@code maintenance_events}.
 */
@Repository
public class MachineQueryRepository {

    private final JdbcClient jdbcClient;

    public MachineQueryRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<MachineDto> findAll() {
        String sql = """
                SELECT id, name, model, location, installed_at, service_interval_days
                FROM machines
                ORDER BY name ASC, id ASC
                """;
        return jdbcClient.sql(sql)
                .query(MachineQueryRepository::mapMachineRow)
                .list();
    }

    public boolean existsById(UUID id) {
        Boolean exists = jdbcClient.sql("SELECT EXISTS(SELECT 1 FROM machines WHERE id = :id)")
                .param("id", id)
                .query(Boolean.class)
                .single();
        return Boolean.TRUE.equals(exists);
    }

    public List<MaintenanceEventDto> findHistoryByMachineId(UUID machineId) {
        String sql = """
                SELECT id, machine_id, performed_at, type, description, performed_by
                FROM maintenance_events
                WHERE machine_id = :machineId
                ORDER BY performed_at DESC, id DESC
                """;
        return jdbcClient.sql(sql)
                .param("machineId", machineId)
                .query(MachineQueryRepository::mapMaintenanceEventRow)
                .list();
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
