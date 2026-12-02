package com.fixflow.mcp.tool;

import java.time.Instant;
import java.util.UUID;

public record OpenReportSummary(
        UUID id,
        UUID machineId,
        String description,
        Instant createdAt) {
}
