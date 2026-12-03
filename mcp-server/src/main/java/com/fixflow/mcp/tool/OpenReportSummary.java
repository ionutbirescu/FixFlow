package com.fixflow.mcp.tool;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.UUID;

public record OpenReportSummary(
        UUID id,
        UUID machineId,
        String description,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant createdAt) {
}
