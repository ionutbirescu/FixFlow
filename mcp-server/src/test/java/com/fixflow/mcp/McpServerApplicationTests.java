package com.fixflow.mcp;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

@SpringBootTest
class McpServerApplicationTests extends AbstractMcpServerIntegrationTest {

    @Autowired
    private JdbcClient jdbcClient;

    @Test
    void contextLoads() {
    }

    @Test
    void connectsAsAReadOnlyUserThatCanSelectButNotWrite() {
        Long machineCount = jdbcClient.sql("SELECT COUNT(*) FROM machines")
                .query(Long.class)
                .single();
        assertThat(machineCount).isEqualTo(5L);

        assertThatExceptionOfType(DataAccessException.class).isThrownBy(() ->
                jdbcClient.sql("""
                                INSERT INTO machines (name, model, location, installed_at, service_interval_days)
                                VALUES ('x', 'x', 'x', CURRENT_DATE, 30)
                                """)
                        .update());
    }
}
