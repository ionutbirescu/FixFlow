package com.fixflow.read.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.event.KafkaTopics;
import com.fixflow.contracts.event.ReportCreatedEvent;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.kafka.KafkaConnectionDetails;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

/**
 * Configures the {@code report.created} Kafka consumer with manual acknowledgment, fixed-backoff retries,
 * and dead-letter routing to {@value KafkaTopics#REPORT_CREATED_DLT}.
 */
@Configuration
@EnableKafka
@EnableConfigurationProperties(KafkaConsumerProperties.class)
public class KafkaConsumerConfig {

    @Bean
    @ConditionalOnMissingBean(ReportCreatedHandler.class)
    ReportCreatedHandler loggingReportCreatedHandler() {
        return new LoggingReportCreatedHandler();
    }

    @Bean
    ConsumerFactory<String, ReportCreatedEvent> reportCreatedConsumerFactory(
            KafkaProperties kafkaProperties,
            ObjectProvider<KafkaConnectionDetails> kafkaConnectionDetails,
            ObjectMapper objectMapper) {
        Map<String, Object> props = consumerProps(kafkaProperties, kafkaConnectionDetails);

        ErrorHandlingDeserializer<String> keyDeserializer =
                new ErrorHandlingDeserializer<>(new StringDeserializer()).keyDeserializer(true);

        JsonDeserializer<ReportCreatedEvent> jsonDeserializer =
                new JsonDeserializer<>(ReportCreatedEvent.class, objectMapper);
        jsonDeserializer.addTrustedPackages("com.fixflow.contracts.event");
        jsonDeserializer.setUseTypeHeaders(false);
        ErrorHandlingDeserializer<ReportCreatedEvent> valueDeserializer =
                new ErrorHandlingDeserializer<>(jsonDeserializer);

        return new DefaultKafkaConsumerFactory<>(props, keyDeserializer, valueDeserializer);
    }

    @Bean
    ConsumerFactory<String, byte[]> dltConsumerFactory(
            KafkaProperties kafkaProperties,
            ObjectProvider<KafkaConnectionDetails> kafkaConnectionDetails) {
        Map<String, Object> props = consumerProps(kafkaProperties, kafkaConnectionDetails);
        return new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new ByteArrayDeserializer());
    }

    private static Map<String, Object> consumerProps(
            KafkaProperties kafkaProperties,
            ObjectProvider<KafkaConnectionDetails> kafkaConnectionDetails) {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildConsumerProperties(null));
        kafkaConnectionDetails.ifAvailable(details ->
                props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, details.getConsumer().getBootstrapServers()));
        return props;
    }

    @Bean
    ProducerFactory<Object, Object> dltProducerFactory(
            KafkaProperties kafkaProperties,
            ObjectProvider<KafkaConnectionDetails> kafkaConnectionDetails,
            ObjectMapper objectMapper) {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildProducerProperties(null));
        kafkaConnectionDetails.ifAvailable(details ->
                props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, details.getProducer().getBootstrapServers()));

        Serializer<Object> keySerializer = new DelegatingByTypeSerializer(Map.of(
                String.class, new StringSerializer(),
                byte[].class, new ByteArraySerializer()
        ), true);
        Map<Class<?>, Serializer<?>> valueDelegates = Map.of(
                byte[].class, new ByteArraySerializer(),
                ReportCreatedEvent.class, new JsonSerializer<>(objectMapper)
        );
        Serializer<Object> valueSerializer = new DelegatingByTypeSerializer(valueDelegates, true);

        return new DefaultKafkaProducerFactory<>(props, keySerializer, valueSerializer);
    }

    @Bean
    KafkaTemplate<Object, Object> kafkaTemplate(ProducerFactory<Object, Object> dltProducerFactory) {
        return new KafkaTemplate<>(dltProducerFactory);
    }

    @Bean
    CommonErrorHandler kafkaCommonErrorHandler(
            KafkaTemplate<Object, Object> kafkaTemplate,
            KafkaConsumerProperties properties) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, exception) -> new TopicPartition(KafkaTopics.REPORT_CREATED_DLT, record.partition()));

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(
                recoverer,
                new FixedBackOff(properties.retryBackoffMs(), properties.maxRetries()));
        errorHandler.setCommitRecovered(true);
        return errorHandler;
    }

    @Bean
    ConcurrentKafkaListenerContainerFactory<String, ReportCreatedEvent> reportCreatedKafkaListenerContainerFactory(
            ConsumerFactory<String, ReportCreatedEvent> reportCreatedConsumerFactory,
            CommonErrorHandler kafkaCommonErrorHandler,
            KafkaProperties kafkaProperties) {
        ConcurrentKafkaListenerContainerFactory<String, ReportCreatedEvent> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(reportCreatedConsumerFactory);
        factory.setCommonErrorHandler(kafkaCommonErrorHandler);
        factory.setAutoStartup(kafkaProperties.getListener().isAutoStartup());
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        return factory;
    }

    @Bean
    ConcurrentKafkaListenerContainerFactory<String, byte[]> dltKafkaListenerContainerFactory(
            ConsumerFactory<String, byte[]> dltConsumerFactory,
            KafkaProperties kafkaProperties) {
        ConcurrentKafkaListenerContainerFactory<String, byte[]> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(dltConsumerFactory);
        factory.setAutoStartup(kafkaProperties.getListener().isAutoStartup());
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        return factory;
    }
}
