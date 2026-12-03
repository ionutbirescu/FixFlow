package com.fixflow.read.kafka;

import com.fixflow.contracts.event.KafkaTopics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Consumes dead-lettered messages from {@value KafkaTopics#REPORT_CREATED_DLT}, logs full diagnostic
 * metadata, and always acknowledges so poison pills never loop.
 */
@Component
public class DeadLetterListener {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterListener.class);
    static final int MAX_PAYLOAD_PREVIEW_CHARS = 1000;

    @KafkaListener(
            topics = KafkaTopics.REPORT_CREATED_DLT,
            groupId = KafkaTopics.S2_GROUP_ID + "-dlt",
            containerFactory = "dltKafkaListenerContainerFactory")
    public void onDeadLetter(ConsumerRecord<String, byte[]> record, Acknowledgment acknowledgment) {
        try {
            Headers headers = record.headers();
            String originalTopic = readStringHeader(headers, KafkaHeaders.DLT_ORIGINAL_TOPIC);
            Integer originalPartition = readIntHeader(headers, KafkaHeaders.DLT_ORIGINAL_PARTITION);
            Long originalOffset = readLongHeader(headers, KafkaHeaders.DLT_ORIGINAL_OFFSET);
            String exceptionClass = readStringHeader(headers, KafkaHeaders.DLT_EXCEPTION_FQCN);
            String exceptionMessage = readStringHeader(headers, KafkaHeaders.DLT_EXCEPTION_MESSAGE);
            String payload = previewPayload(record.value());

            log.error(
                    "Dead-lettered message consumed: key={}, dltTopic={}, dltPartition={}, dltOffset={}, "
                            + "originalTopic={}, originalPartition={}, originalOffset={}, "
                            + "exceptionClass={}, exceptionMessage={}, payload={}",
                    record.key(),
                    record.topic(),
                    record.partition(),
                    record.offset(),
                    originalTopic,
                    originalPartition,
                    originalOffset,
                    exceptionClass,
                    exceptionMessage,
                    payload);
        } finally {
            acknowledgment.acknowledge();
        }
    }

    private static String readStringHeader(Headers headers, String name) {
        Header header = headers.lastHeader(name);
        if (header == null || header.value() == null) {
            return null;
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }

    private static Integer readIntHeader(Headers headers, String name) {
        Header header = headers.lastHeader(name);
        if (header == null || header.value() == null || header.value().length != Integer.BYTES) {
            return null;
        }
        return ByteBuffer.wrap(header.value()).getInt();
    }

    private static Long readLongHeader(Headers headers, String name) {
        Header header = headers.lastHeader(name);
        if (header == null || header.value() == null || header.value().length != Long.BYTES) {
            return null;
        }
        return ByteBuffer.wrap(header.value()).getLong();
    }

    private static String previewPayload(byte[] value) {
        if (value == null) {
            return null;
        }
        String text = new String(value, StandardCharsets.UTF_8);
        return text.length() <= MAX_PAYLOAD_PREVIEW_CHARS
                ? text
                : text.substring(0, MAX_PAYLOAD_PREVIEW_CHARS);
    }
}
