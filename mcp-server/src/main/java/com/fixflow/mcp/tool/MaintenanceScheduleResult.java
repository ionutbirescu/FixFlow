package com.fixflow.mcp.tool;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record MaintenanceScheduleResult(
        UUID machineId,
        Instant lastPreventiveServiceAt,
        int serviceIntervalDays,
        LocalDate nextServiceDueDate,
        long daysUntilDue) {
}
