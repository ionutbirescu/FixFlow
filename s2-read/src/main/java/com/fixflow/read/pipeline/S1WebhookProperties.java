package com.fixflow.read.pipeline;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * Configuration properties under {@code fixflow.s1.*} for calling S1's internal webhook.
 */
@ConfigurationProperties(prefix = "fixflow.s1")
public record S1WebhookProperties(
        String baseUrl,
        String webhookSecret,
        Integer connectTimeoutMs,
        Integer readTimeoutMs,
        Integer webhookMaxRetries,
        Long webhookInitialBackoffMs) {

    public static final String DEFAULT_BASE_URL = "http://localhost:8081";
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 5000;
    public static final int DEFAULT_READ_TIMEOUT_MS = 10000;
    public static final int DEFAULT_WEBHOOK_MAX_RETRIES = 3;
    public static final long DEFAULT_WEBHOOK_INITIAL_BACKOFF_MS = 500L;

    public S1WebhookProperties {
        if (!StringUtils.hasText(baseUrl)) {
            baseUrl = DEFAULT_BASE_URL;
        }
        if (connectTimeoutMs == null) {
            connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;
        }
        if (readTimeoutMs == null) {
            readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;
        }
        if (webhookMaxRetries == null) {
            webhookMaxRetries = DEFAULT_WEBHOOK_MAX_RETRIES;
        }
        if (webhookInitialBackoffMs == null) {
            webhookInitialBackoffMs = DEFAULT_WEBHOOK_INITIAL_BACKOFF_MS;
        }
    }
}
