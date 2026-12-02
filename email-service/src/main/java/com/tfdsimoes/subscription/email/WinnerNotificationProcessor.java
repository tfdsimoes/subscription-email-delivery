package com.tfdsimoes.subscription.email;

import com.tfdsimoes.subscription.common.events.WinnerNotificationRequestedV1;
import com.tfdsimoes.subscription.common.redis.RedisStreamEventSerializer;
import com.tfdsimoes.subscription.common.redis.RedisStreamProperties;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/** Processes one stream entry; an entry is acknowledged only after delivery or dead-lettering. */
@Component
public class WinnerNotificationProcessor {

    private static final Logger LOGGER = LoggerFactory.getLogger(WinnerNotificationProcessor.class);
    private static final String PAYLOAD_FIELD = "payload";
    private static final String PROCESSING = "processing";
    private static final String COMPLETED = "completed";
    private static final String PROCESSED_KEY_PREFIX = "subscription:email:processed:";
    private static final String RETRY_KEY_PREFIX = "subscription:email:retry:";
    private static final String RETRY_AFTER_KEY_PREFIX = "subscription:email:retry-after:";
    private static final String DEAD_LETTER_MARKER_PREFIX = "subscription:email:dead-lettered:";
    private static final String DEAD_LETTER_INDEX_PREFIX = "subscription:email:dead-letter-index:";

    private static final DefaultRedisScript<String> DEAD_LETTER_SCRIPT = new DefaultRedisScript<>("""
            local existing = redis.call('HGET', KEYS[2], ARGV[1])
            if existing then
                redis.call('SET', KEYS[3], existing, 'PX', ARGV[5])
                return existing
            end
            local id = redis.call('XADD', KEYS[1], '*',
                'sourceMessageId', ARGV[1],
                'deliveryAttempts', ARGV[2],
                'failureType', ARGV[3],
                'payload', ARGV[4])
            redis.call('HSET', KEYS[2], ARGV[1], id)
            redis.call('PEXPIRE', KEYS[2], ARGV[5])
            redis.call('SET', KEYS[3], id, 'PX', ARGV[5])
            return id
            """, String.class);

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
        properties.validate();
    }

    /**
     * @return true when the entry was acknowledged, false while it remains pending for retry
     */
    public boolean process(MapRecord<String, String, String> record) {
        Boolean alreadyDeadLettered = isAlreadyDeadLettered(record);
        if (alreadyDeadLettered == null) {
            return false;
        }
        if (alreadyDeadLettered) {
            return acknowledgeAndClean(record);
        }
        if (isWaitingForRetry(record)) {
            return false;
        }

        WinnerNotificationRequestedV1 event;
        try {
            String payload = record.getValue().get(PAYLOAD_FIELD);
            if (payload == null || payload.isBlank()) {
                throw new IllegalArgumentException("missing payload field");
            }
            event = serializer.deserialize(payload.getBytes(StandardCharsets.UTF_8),
                    WinnerNotificationRequestedV1.class);
        } catch (RuntimeException exception) {
            return recordDeliveryFailure(record, exception);
        }

        String processedKey = processedKey(event);
        String state;
        try {
            state = redis.opsForValue().get(processedKey);
            if (COMPLETED.equals(state)) {
                return acknowledgeAndClean(record);
            }
            if (PROCESSING.equals(state)) {
                return false;
            }
            Boolean acquired = redis.opsForValue().setIfAbsent(
                    processedKey, PROCESSING, properties.getProcessingLease());
            if (!Boolean.TRUE.equals(acquired)) {
                state = redis.opsForValue().get(processedKey);
                if (COMPLETED.equals(state)) {
                    return acknowledgeAndClean(record);
                }
                return false;
            }
        } catch (RuntimeException exception) {
            LOGGER.warn("Unable to reserve notification event {}; leaving stream entry pending", event.eventId());
            return false;
        }

        try {
            delivery.deliver(event);
        } catch (RuntimeException exception) {
            try {
                redis.delete(processedKey);
            } catch (RuntimeException ignored) {
                // The processing lease expires if cleanup cannot reach Redis.
            }
            return recordDeliveryFailure(record, exception);
        }

        try {
            redis.opsForValue().set(processedKey, COMPLETED, properties.getProcessedEventTtl());
        } catch (RuntimeException exception) {
            LOGGER.warn("Notification event {} was delivered but its completion marker was not confirmed",
                    event.eventId());
            return false;
        }
        return acknowledgeAndClean(record);
    }

    private Boolean isAlreadyDeadLettered(MapRecord<String, String, String> record) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(deadLetterMarkerKey(record)));
        } catch (RuntimeException exception) {
            LOGGER.warn("Unable to check dead-letter status for stream entry {}; leaving it pending",
                    record.getId());
            return null;
        }
    }

    private boolean isWaitingForRetry(MapRecord<String, String, String> record) {
        try {
            Long remaining = redis.getExpire(retryAfterKey(record), TimeUnit.MILLISECONDS);
            return remaining != null && remaining > 0;
        } catch (RuntimeException exception) {
            LOGGER.warn("Unable to check retry delay for stream entry {}; leaving it pending", record.getId());
            return true;
        }
    }

    private boolean recordDeliveryFailure(MapRecord<String, String, String> record, RuntimeException failure) {
        String retryKey = retryKey(record);
        Long attempts;
        try {
            attempts = redis.opsForValue().increment(retryKey);
        } catch (RuntimeException exception) {
            deferAfterRetryStateFailure(record, "could not increment retry counter", null);
            return false;
        }
        if (attempts == null) {
            deferAfterRetryStateFailure(record, "retry counter was unavailable", null);
            return false;
        }

        Boolean counterExpired;
        try {
            counterExpired = redis.expire(retryKey, properties.getRetryStateTtl());
        } catch (RuntimeException exception) {
            deferAfterRetryStateFailure(record, "could not apply retry-counter TTL", attempts);
            return false;
        }
        if (!Boolean.TRUE.equals(counterExpired)) {
            deferAfterRetryStateFailure(record, "retry-counter TTL was not applied", attempts);
            return false;
        }

        if (attempts >= properties.getMaxDeliveryAttempts()) {
            if (!deadLetter(record, attempts, failure)) {
                scheduleRetryAfterFailure(record);
                return false;
            }
            return acknowledgeAndClean(record);
        }

        try {
            scheduleRetry(record, retryDelay(attempts));
        } catch (RuntimeException exception) {
            LOGGER.warn("Unable to persist retry backoff for winner notification entry {}; it remains pending",
                    record.getId());
            scheduleRetryAfterFailure(record);
            return false;
        }
        LOGGER.warn("Winner notification entry {} failed; delivery attempt {}/{} will be retried",
                record.getId(), attempts, properties.getMaxDeliveryAttempts());
        return false;
    }

    private void deferAfterRetryStateFailure(
            MapRecord<String, String, String> record, String reason, Long attempts) {
        LOGGER.warn("For winner notification entry {}, {}; applying a safe retry delay",
                record.getId(), reason);
        if (attempts != null) {
            try {
                redis.opsForValue().set(
                        retryKey(record), Long.toString(attempts), properties.getRetryStateTtl());
            } catch (RuntimeException exception) {
                LOGGER.warn("Unable to restore retry-counter TTL for winner notification entry {}; it remains pending",
                        record.getId());
            }
        }
        scheduleRetryAfterFailure(record);
    }

    private void scheduleRetryAfterFailure(MapRecord<String, String, String> record) {
        try {
            scheduleRetry(record, properties.getRetryMaxBackoff());
        } catch (RuntimeException exception) {
            LOGGER.warn("Unable to persist fallback retry delay for winner notification entry {}; it remains pending",
                    record.getId());
        }
    }

    private boolean deadLetter(MapRecord<String, String, String> record, long attempts, RuntimeException failure) {
        String stream = streams.getWinnerNotifications();
        String indexKey = DEAD_LETTER_INDEX_PREFIX + stream + ":" + properties.getGroup();
        try {
            String id = redis.execute(
                    DEAD_LETTER_SCRIPT,
                    List.of(stream + "-dead-letter", indexKey, deadLetterMarkerKey(record)),
                    record.getId().getValue(),
                    Long.toString(attempts),
                    failure.getClass().getSimpleName(),
                    record.getValue().getOrDefault(PAYLOAD_FIELD, ""),
                    Long.toString(properties.getDeadLetterIndexTtl().toMillis()));
            if (id == null) {
                throw new IllegalStateException("dead-letter operation was not confirmed");
            }
            LOGGER.warn("Dead-lettered winner notification entry {} after {} attempts", record.getId(), attempts);
            return true;
        } catch (RuntimeException exception) {
            LOGGER.warn("Unable to dead-letter winner notification entry {}; it remains pending", record.getId());
            return false;
        }
    }

    private boolean acknowledgeAndClean(MapRecord<String, String, String> record) {
        try {
            Long acknowledged = redis.opsForStream().acknowledge(
                    streams.getWinnerNotifications(), properties.getGroup(), record.getId());
            if (acknowledged == null) {
                throw new IllegalStateException("acknowledgment was not confirmed");
            }
        } catch (RuntimeException exception) {
            LOGGER.warn("Unable to acknowledge winner notification entry {}; it remains pending", record.getId());
            return false;
        }
        try {
            redis.delete(retryKey(record));
            redis.delete(retryAfterKey(record));
        } catch (RuntimeException exception) {
            LOGGER.warn("Acknowledged winner notification entry {}, but could not clear retry state", record.getId());
        }
        return true;
    }

    private void scheduleRetry(MapRecord<String, String, String> record, Duration delay) {
        redis.opsForValue().set(retryAfterKey(record), "1", delay);
    }

    private Duration retryDelay(long attempts) {
        long delay = properties.getRetryInitialBackoff().toMillis();
        long maximum = properties.getRetryMaxBackoff().toMillis();
        for (long attempt = 1; attempt < attempts && delay < maximum; attempt++) {
            delay = delay > maximum / 2 ? maximum : delay * 2;
        }
        return Duration.ofMillis(Math.min(delay, maximum));
    }

    private String processedKey(WinnerNotificationRequestedV1 event) {
        return PROCESSED_KEY_PREFIX + event.eventId();
    }

    private String retryKey(MapRecord<String, String, String> record) {
        return RETRY_KEY_PREFIX + streams.getWinnerNotifications() + ":" + record.getId().getValue();
    }

    private String retryAfterKey(MapRecord<String, String, String> record) {
        return RETRY_AFTER_KEY_PREFIX + streams.getWinnerNotifications() + ":" + record.getId().getValue();
    }

    private String deadLetterMarkerKey(MapRecord<String, String, String> record) {
        return DEAD_LETTER_MARKER_PREFIX + streams.getWinnerNotifications() + ":" + properties.getGroup()
                + ":" + record.getId().getValue();
    }
}
