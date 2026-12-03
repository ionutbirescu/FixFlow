package com.fixflow.mcp.tool;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record MaintenanceScheduleResult(
        UUID machineId,
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant lastPreventiveServiceAt,
        int serviceIntervalDays,
        @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate nextServiceDueDate,
        long daysUntilDue) {
}
