package com.fixflow.read.kafka;

import com.fixflow.contracts.event.ReportCreatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Default placeholder {@link ReportCreatedHandler} that logs incoming events until the AI pipeline bean is provided.
 */
public class LoggingReportCreatedHandler implements ReportCreatedHandler {

    private static final Logger log = LoggerFactory.getLogger(LoggingReportCreatedHandler.class);

    @Override
    public void handle(ReportCreatedEvent event) {
        log.info("Received ReportCreatedEvent reportId={}, machineId={}, imageId={}",
                event.reportId(), event.machineId(), event.imageId());
    }
}
