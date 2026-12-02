package com.tfdsimoes.subscription.email;

import com.tfdsimoes.subscription.common.events.WinnerNotificationRequestedV1;
import com.tfdsimoes.subscription.common.redis.RedisStreamEventSerializer;
import com.tfdsimoes.subscription.common.redis.RedisStreamProperties;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Processes one stream entry; an entry is acknowledged only after delivery or dead-lettering. */
@Component
public class WinnerNotificationProcessor {

    private static final Logger LOGGER = LoggerFactory.getLogger(WinnerNotificationProcessor.class);
    private static final String PAYLOAD_FIELD = "payload";
    private static final String PROCESSED_KEY_PREFIX = "subscription:email:processed:";
    private static final String RETRY_KEY_PREFIX = "subscription:email:retry:";

    private final StringRedisTemplate redis;
    private final RedisStreamProperties streams;
    private final EmailConsumerProperties properties;
    private final RedisStreamEventSerializer serializer;
    private final WinnerNotificationDelivery delivery;

    public WinnerNotificationProcessor(
            StringRedisTemplate redis,
            RedisStreamProperties streams,
            EmailConsumerProperties properties,
            RedisStreamEventSerializer serializer,
            WinnerNotificationDelivery delivery) {
        this.redis = redis;
        this.streams = streams;
        this.properties = properties;
        this.serializer = serializer;
        this.delivery = delivery;
    }

    public void process(MapRecord<String, String, String> record) {
        try {
            processEvent(record);
            acknowledge(record);
            try {
                clearRetryCount(record);
            } catch (RuntimeException exception) {
                LOGGER.warn("Acknowledged winner notification entry {}, but could not clear its retry count",
                        record.getId(), exception);
            }
        } catch (Exception exception) {
            recordFailure(record, exception);
        }
    }

    private void processEvent(MapRecord<String, String, String> record) {
        String payload = record.getValue().get(PAYLOAD_FIELD);
        if (payload == null || payload.isBlank()) {
            throw new IllegalArgumentException("Stream entry is missing its payload field");
        }
        WinnerNotificationRequestedV1 event = serializer.deserialize(
                payload.getBytes(StandardCharsets.UTF_8), WinnerNotificationRequestedV1.class);

        String processedKey = PROCESSED_KEY_PREFIX + event.eventId();
        Boolean firstDelivery = redis.opsForValue().setIfAbsent(processedKey, record.getId().getValue());
        if (firstDelivery == null) {
            throw new IllegalStateException("Unable to record notification idempotency key");
        }
        if (!firstDelivery) {
            return;
        }

        try {
            delivery.deliver(event);
        } catch (RuntimeException exception) {
            redis.delete(processedKey);
            throw exception;
        }
    }

    private void recordFailure(MapRecord<String, String, String> record, Exception exception) {
        try {
            String retryKey = retryKey(record);
            Long attempts = redis.opsForValue().increment(retryKey);
            if (attempts == null) {
                throw new IllegalStateException("Unable to increment notification retry count");
            }
            if (attempts >= properties.getMaxDeliveryAttempts()) {
                deadLetter(record, attempts, exception);
                acknowledge(record);
                clearRetryCount(record);
                LOGGER.error("Dead-lettered winner notification stream entry {}", record.getId(), exception);
            } else {
                LOGGER.warn("Winner notification stream entry {} failed (attempt {}/{}); it remains pending",
                        record.getId(), attempts, properties.getMaxDeliveryAttempts(), exception);
            }
        } catch (Exception retryException) {
            LOGGER.error("Unable to record or dead-letter winner notification stream entry {}; it remains pending",
                    record.getId(), retryException);
        }
    }

    private void deadLetter(MapRecord<String, String, String> record, long attempts, Exception exception) {
        String deadLetterStream = streams.getWinnerNotifications() + "-dead-letter";
        Map<String, String> deadLetter = Map.of(
                "sourceMessageId", record.getId().getValue(),
                "deliveryAttempts", Long.toString(attempts),
                "error", exception.getClass().getSimpleName() + ": " + String.valueOf(exception.getMessage()),
                "payload", record.getValue().getOrDefault(PAYLOAD_FIELD, ""));
        redis.opsForStream().add(StreamRecords.newRecord().in(deadLetterStream).ofMap(deadLetter));
    }

    private void acknowledge(MapRecord<String, String, String> record) {
        Long acknowledged = redis.opsForStream().acknowledge(
                streams.getWinnerNotifications(), properties.getGroup(), record.getId());
        if (acknowledged == null || acknowledged == 0) {
            throw new IllegalStateException("Redis did not acknowledge stream entry " + record.getId());
        }
    }

    private void clearRetryCount(MapRecord<String, String, String> record) {
        redis.delete(retryKey(record));
    }

    private String retryKey(MapRecord<String, String, String> record) {
        return RETRY_KEY_PREFIX + streams.getWinnerNotifications() + ":" + record.getId().getValue();
    }
}
