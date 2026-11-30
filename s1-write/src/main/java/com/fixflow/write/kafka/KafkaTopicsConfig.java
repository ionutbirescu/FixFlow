package com.fixflow.write.kafka;

import com.fixflow.contracts.event.KafkaTopics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * {@value KafkaTopics#REPORT_CREATED} and its dead-letter topic, 3 partitions each. Spring's {@code KafkaAdmin}
 * creates them on startup when they don't exist (Compose's {@code kafka-init} normally already has), so S1
 * also works against a fresh broker with auto-create off.
 */
@Configuration
public class KafkaTopicsConfig {

    private final int replicas;

    public KafkaTopicsConfig(@Value("${fixflow.kafka.topic-replicas:1}") int replicas) {
        this.replicas = replicas;
    }

    @Bean
    NewTopic reportCreatedTopic() {
        return TopicBuilder.name(KafkaTopics.REPORT_CREATED)
                .partitions(KafkaTopics.REPORT_CREATED_PARTITIONS)
                .replicas(replicas)
                .build();
    }

    @Bean
    NewTopic reportCreatedDeadLetterTopic() {
        // Same partition count: Spring Kafka's dead-letter publisher keeps a record's partition by default
        return TopicBuilder.name(KafkaTopics.REPORT_CREATED_DLT)
                .partitions(KafkaTopics.REPORT_CREATED_PARTITIONS)
                .replicas(replicas)
                .build();
    }
}
