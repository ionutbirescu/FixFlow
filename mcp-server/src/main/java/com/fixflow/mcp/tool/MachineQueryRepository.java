package com.fixflow.mcp.tool;

import com.fixflow.contracts.api.MachineDto;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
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
}
