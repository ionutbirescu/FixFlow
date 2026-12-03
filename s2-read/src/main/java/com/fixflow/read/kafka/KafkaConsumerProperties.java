package com.fixflow.read.kafka;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Retry and backoff settings under {@code fixflow.kafka.*}.
 */
@ConfigurationProperties(prefix = "fixflow.kafka")
public record KafkaConsumerProperties(Long retryBackoffMs, Long maxRetries) {

    public static final long DEFAULT_RETRY_BACKOFF_MS = 2000L;
    public static final long DEFAULT_MAX_RETRIES = 3L;

    public KafkaConsumerProperties {
        if (retryBackoffMs == null) {
            retryBackoffMs = DEFAULT_RETRY_BACKOFF_MS;
        }
        if (maxRetries == null) {
            maxRetries = DEFAULT_MAX_RETRIES;
        }
    }
}
