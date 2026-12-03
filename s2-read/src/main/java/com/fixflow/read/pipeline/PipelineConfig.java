package com.fixflow.read.pipeline;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Configures {@link S1WebhookProperties} and the {@link S1WebhookClient} bean with connect/read timeouts.
 */
@Configuration
@EnableConfigurationProperties(S1WebhookProperties.class)
public class PipelineConfig {

    @Bean
    S1WebhookClient s1WebhookClient(RestClient.Builder restClientBuilder, S1WebhookProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(properties.connectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(properties.readTimeoutMs()));

        RestClient restClient = restClientBuilder
                .clone()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
        return new S1WebhookClient(restClient, properties);
    }
}
