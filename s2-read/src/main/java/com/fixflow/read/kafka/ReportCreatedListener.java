package com.fixflow.read.kafka;

import com.fixflow.contracts.event.KafkaTopics;
import com.fixflow.contracts.event.ReportCreatedEvent;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Listens on {@value KafkaTopics#REPORT_CREATED} and acknowledges offsets only after successful handling.
 */
@Component
public class ReportCreatedListener {

    private final ReportCreatedHandler reportCreatedHandler;

    public ReportCreatedListener(ReportCreatedHandler reportCreatedHandler) {
        this.reportCreatedHandler = reportCreatedHandler;
    }

    @KafkaListener(
            topics = KafkaTopics.REPORT_CREATED,
            groupId = KafkaTopics.S2_GROUP_ID,
            containerFactory = "reportCreatedKafkaListenerContainerFactory")
    public void onReportCreated(ReportCreatedEvent event, Acknowledgment acknowledgment) {
        reportCreatedHandler.handle(event);
        acknowledgment.acknowledge();
    }
}
