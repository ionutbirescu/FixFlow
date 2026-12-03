package com.fixflow.read.pipeline;

import com.fixflow.contracts.webhook.ReportReadyWebhook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.util.Objects;

/**
 * HTTP client for S1's {@value ReportReadyWebhook#PATH} webhook with exponential-backoff retries
 * on transient 5xx and I/O errors.
 */
public class S1WebhookClient {

    private static final Logger log = LoggerFactory.getLogger(S1WebhookClient.class);
    private static final int MAX_BACKOFF_SHIFT = 30;

    private final RestClient restClient;
    private final S1WebhookProperties properties;

    public S1WebhookClient(RestClient restClient, S1WebhookProperties properties) {
        this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public S1WebhookClient(RestClient.Builder restClientBuilder, S1WebhookProperties properties) {
        this(
                Objects.requireNonNull(restClientBuilder, "restClientBuilder must not be null")
                        .baseUrl(Objects.requireNonNull(properties, "properties must not be null").baseUrl())
                        .build(),
                properties);
    }

    public void notifyReportReady(ReportReadyWebhook payload) {
        Objects.requireNonNull(payload, "payload must not be null");
        String secret = properties.webhookSecret();
        if (!StringUtils.hasText(secret)) {
            throw new IllegalStateException("fixflow.s1.webhook-secret (WEBHOOK_SECRET) must not be blank");
        }

        int maxRetries = Math.max(0, properties.webhookMaxRetries());
        long initialBackoffMs = Math.max(0L, properties.webhookInitialBackoffMs());

        for (int attempt = 0; ; attempt++) {
            try {
                restClient.post()
                        .uri(ReportReadyWebhook.PATH)
                        .header(ReportReadyWebhook.SECRET_HEADER, secret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(payload)
                        .retrieve()
                        .toBodilessEntity();
                return;
            } catch (HttpClientErrorException ex) {
                throw ex;
            } catch (HttpServerErrorException | ResourceAccessException ex) {
                if (attempt >= maxRetries) {
                    throw ex;
                }
                long delayMs = initialBackoffMs * (1L << Math.min(attempt, MAX_BACKOFF_SHIFT));
                log.warn("S1 webhook call failed for reportId={} (attempt {}/{}), retrying in {} ms: {}",
                        payload.reportId(), attempt + 1, maxRetries + 1, delayMs, ex.getMessage());
                sleepBackoff(delayMs);
            }
        }
    }

    private static void sleepBackoff(long delayMs) {
        if (delayMs <= 0L) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to retry S1 webhook", ie);
        }
    }
}
