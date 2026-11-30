package com.fixflow.write.kafka;

import com.fixflow.contracts.event.KafkaTopics;
import com.fixflow.contracts.event.ReportCreatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends {@link ReportCreatedEvent} to {@value KafkaTopics#REPORT_CREATED}, keyed by {@code reportId}, once the
 * transaction that saved the report has committed. A rolled-back upload sends nothing, and S2 never gets an
 * event for a report it can't read yet.
 */
@Component
public class ReportCreatedPublisher {

    private static final Logger log = LoggerFactory.getLogger(ReportCreatedPublisher.class);

    private final KafkaTemplate<String, ReportCreatedEvent> kafka;

    public ReportCreatedPublisher(KafkaTemplate<String, ReportCreatedEvent> kafka) {
        this.kafka = kafka;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReportCreated(ReportCreatedEvent event) {
        String key = event.reportId().toString();
        try {
            kafka.send(KafkaTopics.REPORT_CREATED, key, event).whenComplete((result, error) -> {
                if (error != null) {
                    log.error("Could not publish {} for report {}; it stays PENDING", KafkaTopics.REPORT_CREATED, key, error);
                } else {
                    log.info("Published {} for report {} (partition {}, offset {})", KafkaTopics.REPORT_CREATED, key,
                            result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
                }
            });
        } catch (RuntimeException e) {
            // The report is committed and the client gets its 202 either way; S2 just never hears about it
            log.error("Could not publish {} for report {}; it stays PENDING", KafkaTopics.REPORT_CREATED, key, e);
        }
    }
}
