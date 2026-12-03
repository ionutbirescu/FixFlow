package com.fixflow.read.pipeline;

import com.fixflow.contracts.ai.AiReportException;
import com.fixflow.contracts.ai.AiReportResult;
import com.fixflow.contracts.ai.AiReportService;
import com.fixflow.contracts.event.ReportCreatedEvent;
import com.fixflow.contracts.model.ReportStatus;
import com.fixflow.contracts.webhook.ReportReadyWebhook;
import com.fixflow.read.kafka.ReportCreatedHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Processes {@link ReportCreatedEvent} messages by generating an AI maintenance report, persisting
 * it idempotently into {@code ai_reports}, and notifying S1 via {@link S1WebhookClient}.
 */
@Service
public class ReportProcessingPipeline implements ReportCreatedHandler {

    private static final Logger log = LoggerFactory.getLogger(ReportProcessingPipeline.class);

    private final AiReportService aiReportService;
    private final AiReportRepository aiReportRepository;
    private final S1WebhookClient s1WebhookClient;

    public ReportProcessingPipeline(
            AiReportService aiReportService,
            AiReportRepository aiReportRepository,
            S1WebhookClient s1WebhookClient) {
        this.aiReportService = aiReportService;
        this.aiReportRepository = aiReportRepository;
        this.s1WebhookClient = s1WebhookClient;
    }

    @Override
    public void handle(ReportCreatedEvent event) {
        if (aiReportRepository.existsByReportId(event.reportId())) {
            Optional<ReportStatus> status = aiReportRepository.findReportStatus(event.reportId());
            if (status.orElse(null) == ReportStatus.PENDING) {
                log.info("AI report already exists for PENDING reportId={}, retrying S1 DONE webhook",
                        event.reportId());
                s1WebhookClient.notifyReportReady(ReportReadyWebhook.done(event.reportId()));
            } else {
                log.info("Duplicate event skipped for reportId={}, status={}",
                        event.reportId(), status.orElse(null));
            }
            return;
        }

        AiReportResult result;
        try {
            result = aiReportService.generate(
                    event.reportId(),
                    event.imageId(),
                    event.machineId(),
                    event.description());
        } catch (AiReportException ex) {
            log.warn("AI report generation failed for reportId={}: {}", event.reportId(), ex.getMessage());
            s1WebhookClient.notifyReportReady(ReportReadyWebhook.failed(event.reportId(), ex.getMessage()));
            return;
        }

        boolean inserted = aiReportRepository.insertIfAbsent(event.reportId(), result);
        if (!inserted) {
            log.info("Concurrent duplicate detected for reportId={} during insert; skipping webhook",
                    event.reportId());
            return;
        }

        s1WebhookClient.notifyReportReady(ReportReadyWebhook.done(event.reportId()));
    }
}
