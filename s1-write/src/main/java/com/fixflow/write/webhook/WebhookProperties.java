package com.fixflow.write.webhook;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code fixflow.webhook.secret}: the {@code WEBHOOK_SECRET} that S2 sends in {@code X-Webhook-Secret}. */
@ConfigurationProperties("fixflow.webhook")
public record WebhookProperties(String secret) {

    public WebhookProperties {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("WEBHOOK_SECRET is not set: copy .env.example to .env and fill it in");
        }
    }
}
