package com.fixflow.mcp;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

@Testcontainers
public abstract class AbstractMcpServerIntegrationTest {

    static final String READONLY_USER = "fixflow_readonly_test";
    static final String READONLY_PASSWORD = "fixflow_readonly_test";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static boolean prepared = false;

    @BeforeAll
    static synchronized void migrateAndCreateReadOnlyRole() {
        if (prepared) {
            return;
        }
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        createReadOnlyRole();
        prepared = true;
    }

    private static void createReadOnlyRole() {
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE " + READONLY_USER + " LOGIN PASSWORD '" + READONLY_PASSWORD + "'");
            statement.execute("GRANT CONNECT ON DATABASE " + POSTGRES.getDatabaseName() + " TO " + READONLY_USER);
            statement.execute("GRANT USAGE ON SCHEMA public TO " + READONLY_USER);
            statement.execute("GRANT SELECT ON ALL TABLES IN SCHEMA public TO " + READONLY_USER);
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to create the read-only test role", e);
        }
    }

    @DynamicPropertySource
    static void readOnlyDatasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> READONLY_USER);
        registry.add("spring.datasource.password", () -> READONLY_PASSWORD);
    }
}
