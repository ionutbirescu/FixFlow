package com.fixflow.write.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code fixflow.uploads.pool.*}: the thread pool that saves uploads (file + database rows).
 *
 * <p>Java's pool semantics: {@code coreSize} threads work first; when they are busy, uploads wait in the queue;
 * only when the queue is full does the pool grow to {@code maxSize} threads; past that an upload is refused
 * with {@code 503}.
 */
@ConfigurationProperties("fixflow.uploads.pool")
public record UploadPoolProperties(int coreSize, int maxSize, int queueCapacity) {

    public UploadPoolProperties {
        if (coreSize < 1 || maxSize < coreSize || queueCapacity < 0) {
            throw new IllegalArgumentException("Invalid upload pool: core " + coreSize + ", max " + maxSize
                    + ", queue " + queueCapacity);
        }
    }
}
