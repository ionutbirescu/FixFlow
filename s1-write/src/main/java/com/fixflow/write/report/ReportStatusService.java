package com.fixflow.write.report;

import com.fixflow.contracts.model.ReportStatus;
import com.fixflow.contracts.webhook.ReportReadyWebhook;
import com.fixflow.write.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Applies S2's webhook: a {@code PENDING} report becomes {@code DONE} or {@code FAILED}. */
@Service
public class ReportStatusService {

    private static final Logger log = LoggerFactory.getLogger(ReportStatusService.class);

    static final int MAX_ERROR_LENGTH = 2000;

    private final ReportRepository reports;
    private final Clock clock;

    public ReportStatusService(ReportRepository reports, Clock clock) {
        this.reports = reports;
        this.clock = clock;
    }

    /**
     * Sets the status, {@code completed_at} and, for {@code FAILED}, {@code error}.
     *
     * <p>Only a {@code PENDING} report changes, in one conditional {@code UPDATE}, so two calls racing for the same
     * report can't both win. A report that is already {@code DONE} or {@code FAILED} is left as it is: S2 retries
     * the webhook, and a retry of a call that did get through must not fail.
     *
     * @throws ApiException 400 for a missing field or {@code PENDING}, 404 for an unknown report
     */
    @Transactional
    public void complete(ReportReadyWebhook webhook) {
        if (webhook == null || webhook.reportId() == null || webhook.status() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "reportId and status (DONE or FAILED) are required");
        }
        if (webhook.status() == ReportStatus.PENDING) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "status must be DONE or FAILED");
        }

        String error = webhook.status() == ReportStatus.FAILED ? errorText(webhook.error()) : null;
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        int updated = reports.completeIfPending(webhook.reportId(), webhook.status(), error, now);
        if (updated == 1) {
            log.info("Report {} is {}{}", webhook.reportId(), webhook.status(), error == null ? "" : ": " + error);
            return;
        }

        ReportEntity report = reports.findById(webhook.reportId()).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "Report " + webhook.reportId() + " not found"));
        log.info("Report {} is already {}; ignoring the webhook with {}", report.getId(), report.getStatus(), webhook.status());
    }

    private static String errorText(String error) {
        if (error == null || error.isBlank()) {
            return "The AI could not produce a report";
        }
        String text = error.strip();
        return text.length() > MAX_ERROR_LENGTH ? text.substring(0, MAX_ERROR_LENGTH) : text;
    }
}
