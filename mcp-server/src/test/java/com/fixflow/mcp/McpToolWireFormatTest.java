package com.fixflow.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientSseClientTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class McpToolWireFormatTest extends AbstractMcpServerIntegrationTest {

    private static final UUID CNC_LATHE_ID = UUID.fromString("00000000-0000-4000-8000-000000000101");
    private static final UUID TECH1_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final ObjectMapper JSON = new ObjectMapper();

    @LocalServerPort
    private int port;

    private UUID imageId;
    private UUID reportId;

    @AfterEach
    void cleanUp() throws SQLException {
        if (reportId == null) {
            return;
        }
        try (Connection connection = adminConnection()) {
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM reports WHERE id = ?")) {
                statement.setObject(1, reportId);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM images WHERE id = ?")) {
                statement.setObject(1, imageId);
                statement.executeUpdate();
            }
        }
    }

    @Test
    void everyToolsDatesAndTimestampsSerializeAsIso8601StringsOverTheRealProtocol() throws Exception {
        insertPendingReport();

        HttpClientSseClientTransport transport = HttpClientSseClientTransport.builder("http://localhost:" + port).build();
        McpSyncClient client = McpClient.sync(transport).build();
        client.initialize();
        try {
            JsonNode machine = callTool(client, "get_machine", Map.of("machineId", CNC_LATHE_ID.toString()));
            LocalDate.parse(machine.get("installedAt").asText());

            JsonNode history = callTool(client, "get_machine_history",
                    Map.of("machineId", CNC_LATHE_ID.toString(), "limit", 1));
            Instant.parse(history.get(0).get("performedAt").asText());

            JsonNode schedule = callTool(client, "get_maintenance_schedule", Map.of("machineId", CNC_LATHE_ID.toString()));
            LocalDate nextServiceDueDate = LocalDate.parse(schedule.get("nextServiceDueDate").asText());
            Instant.parse(schedule.get("lastPreventiveServiceAt").asText());
            assertThat(nextServiceDueDate).isAfter(LocalDate.now().minusYears(1));

            JsonNode openReports = callTool(client, "get_open_reports", Map.of("machineId", CNC_LATHE_ID.toString()));
            assertThat(openReports).hasSize(1);
            Instant createdAt = Instant.parse(openReports.get(0).get("createdAt").asText());
            assertThat(createdAt).isBefore(Instant.now().plusSeconds(5));
        } finally {
            client.closeGracefully();
        }
    }

    private JsonNode callTool(McpSyncClient client, String tool, Map<String, Object> arguments) throws Exception {
        McpSchema.CallToolResult result = client.callTool(
                McpSchema.CallToolRequest.builder().name(tool).arguments(arguments).build());
        assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
        McpSchema.TextContent textContent = (McpSchema.TextContent) result.content().get(0);
        return JSON.readTree(textContent.text());
    }

    private void insertPendingReport() throws SQLException {
        imageId = UUID.randomUUID();
        reportId = UUID.randomUUID();
        try (Connection connection = adminConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO images (id, path, content_type, size_bytes) VALUES (?, ?, 'image/jpeg', 1000)")) {
                statement.setObject(1, imageId);
                statement.setString(2, "/data/images/" + imageId + ".jpg");
                statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO reports (id, machine_id, user_id, image_id, description, status)
                    VALUES (?, ?, ?, ?, ?, 'PENDING')
                    """)) {
                statement.setObject(1, reportId);
                statement.setObject(2, CNC_LATHE_ID);
                statement.setObject(3, TECH1_ID);
                statement.setObject(4, imageId);
                statement.setString(5, "Wire format probe report");
                statement.executeUpdate();
            }
        }
    }
}
