package com.fixflow.write.webhook;

import com.fixflow.contracts.webhook.ReportReadyWebhook;
import com.fixflow.write.report.ReportStatusService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReportReadyController {

    private final ReportStatusService reportStatusService;

    public ReportReadyController(ReportStatusService reportStatusService) {
        this.reportStatusService = reportStatusService;
    }

    /**
     * {@code POST /internal/report-ready}, called by S2 with {@code X-Webhook-Secret}, never by the client.
     * {@code 204} when applied (or already applied), {@code 400}, {@code 401} or {@code 404}.
     */
    @PostMapping(ReportReadyWebhook.PATH)
    public ResponseEntity<Void> reportReady(@RequestBody ReportReadyWebhook webhook) {
        reportStatusService.complete(webhook);
        return ResponseEntity.noContent().build();
    }
}
