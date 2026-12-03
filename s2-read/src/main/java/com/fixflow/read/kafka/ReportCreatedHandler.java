package com.fixflow.read.kafka;

import com.fixflow.contracts.event.ReportCreatedEvent;

/**
 * Processes a {@link ReportCreatedEvent} consumed from {@code report.created}.
 */
public interface ReportCreatedHandler {

    void handle(ReportCreatedEvent event);
}
