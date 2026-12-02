package com.fixflow.mcp.tool;

import com.fixflow.mcp.AbstractMcpServerIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class ReportToolsTest extends AbstractMcpServerIntegrationTest {

    private static final UUID CNC_LATHE_ID = UUID.fromString("00000000-0000-4000-8000-000000000101");
    private static final UUID TECH1_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Autowired
    private ReportTools reportTools;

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
    void getOpenReportsReturnsOnlyPendingReportsForTheMachine() throws SQLException {
        insertPendingReport("Oil leak near the main cylinder");

        List<OpenReportSummary> openReports = reportTools.getOpenReports(CNC_LATHE_ID);

        assertThat(openReports).hasSize(1);
        assertThat(openReports.get(0).id()).isEqualTo(reportId);
        assertThat(openReports.get(0).machineId()).isEqualTo(CNC_LATHE_ID);
        assertThat(openReports.get(0).description()).isEqualTo("Oil leak near the main cylinder");
        assertThat(openReports.get(0).createdAt()).isNotNull();
    }

    @Test
    void getOpenReportsReturnsEmptyForAMachineWithNoPendingReports() {
        assertThat(reportTools.getOpenReports(UUID.randomUUID())).isEmpty();
    }

    private void insertPendingReport(String description) throws SQLException {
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
                statement.setString(5, description);
                statement.executeUpdate();
            }
        }
    }
}
