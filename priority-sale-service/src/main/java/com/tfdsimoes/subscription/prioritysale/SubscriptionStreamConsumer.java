package com.tfdsimoes.subscription.prioritysale;

import com.tfdsimoes.subscription.common.events.PublicSubscriptionCreatedV1;
import com.tfdsimoes.subscription.common.redis.RedisStreamEventSerializer;
import com.tfdsimoes.subscription.common.redis.RedisStreamProperties;
import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
class SubscriptionStreamConsumer {

    private static final Logger LOGGER = LoggerFactory.getLogger(SubscriptionStreamConsumer.class);
    private static final int BATCH_SIZE = 10;

    private final StreamOperations<String, String, String> streamOperations;
    private final RedisStreamProperties streams;
    private final PrioritySaleProperties properties;
    private final RedisStreamEventSerializer eventSerializer;
    private final ObjectMapper objectMapper;
    private final SubscriptionEventProcessor eventProcessor;
    private final PriorityQueueRepository queueRepository;
    private final Clock clock;
    private final String consumerName = "priority-sale-" + UUID.randomUUID();
    private String pendingCursor;

    SubscriptionStreamConsumer(
            StringRedisTemplate redis,
            RedisStreamProperties streams,
            PrioritySaleProperties properties,
            RedisStreamEventSerializer eventSerializer,
            ObjectMapper objectMapper,
            SubscriptionEventProcessor eventProcessor,
            PriorityQueueRepository queueRepository,
            Clock clock) {
        this.streamOperations = redis.opsForStream();
        this.streams = streams;
        this.properties = properties;
        this.eventSerializer = eventSerializer;
        this.objectMapper = objectMapper;
        this.eventProcessor = eventProcessor;
        this.queueRepository = queueRepository;
        this.clock = clock;
    }

    @PostConstruct
    void createConsumerGroup() {
        try {
            streamOperations.createGroup(
                    streams.getPublicSubscriptions(),
                    ReadOffset.from("0"),
                    properties.getConsumerGroup());
        } catch (RedisSystemException exception) {
            if (exception.getMessage() == null || !exception.getMessage().contains("BUSYGROUP")) {
                throw exception;
            }
        }
    }

    @Scheduled(fixedDelayString = "${priority-sale.poll-delay-ms:1000}")
    void poll() {
        try {
            processClaimedMessages();
            List<MapRecord<String, String, String>> records = streamOperations.read(
                    Consumer.from(properties.getConsumerGroup(), consumerName),
                    StreamReadOptions.empty().count(BATCH_SIZE),
                    StreamOffset.create(streams.getPublicSubscriptions(), ReadOffset.lastConsumed()));
            process(records);
        } catch (RuntimeException exception) {
            LOGGER.error("Unable to consume public subscription events; pending messages will be retried", exception);
        }
    }

    private void processClaimedMessages() {
        String cursor = pendingCursor;
        for (int pageNumber = 0; pageNumber < properties.getMaxPendingPagesPerPoll(); pageNumber++) {
            Range<String> range = cursor == null
                    ? Range.unbounded()
                    : Range.rightUnbounded(Range.Bound.exclusive(cursor));
            PendingMessages pending = streamOperations.pending(
                    streams.getPublicSubscriptions(),
                    properties.getConsumerGroup(),
                    range,
                    properties.getPendingPageSize());
            if (pending.isEmpty()) {
                pendingCursor = null;
                return;
            }

            List<RecordId> eligibleIds = new ArrayList<>();
            Map<String, Long> deliveryAttempts = new HashMap<>();
            for (PendingMessage message : pending) {
                if (message.getElapsedTimeSinceLastDelivery().compareTo(properties.getPendingIdleTime()) >= 0) {
                    eligibleIds.add(message.getId());
                    deliveryAttempts.put(message.getIdAsString(), message.getTotalDeliveryCount() + 1);
                }
            }
            if (!eligibleIds.isEmpty()) {
                List<MapRecord<String, String, String>> claimed = streamOperations.claim(
                        streams.getPublicSubscriptions(),
                        properties.getConsumerGroup(),
                        consumerName,
                        properties.getPendingIdleTime(),
                        eligibleIds.toArray(RecordId[]::new));
                process(claimed, deliveryAttempts);
            }

            cursor = pending.get(pending.size() - 1).getIdAsString();
            pendingCursor = cursor;
            if (pending.size() < properties.getPendingPageSize()) {
                pendingCursor = null;
                return;
            }
        }
    }

    private void process(List<MapRecord<String, String, String>> records) {
        process(records, Map.of());
    }

    private void process(List<MapRecord<String, String, String>> records, Map<String, Long> deliveryAttempts) {
        if (records == null) {
            return;
        }
        for (MapRecord<String, String, String> record : records) {
            process(record, deliveryAttempts.getOrDefault(record.getId().getValue(), 1L));
        }
    }

    private void process(MapRecord<String, String, String> record, long deliveryAttempt) {
        String payload = record.getValue().get("payload");
        PublicSubscriptionCreatedV1 event;
        try {
            if (payload == null || payload.isBlank()) {
                throw new IllegalArgumentException("Stream record does not contain a payload");
            }
            event = eventSerializer.deserialize(payload.getBytes(StandardCharsets.UTF_8),
                    PublicSubscriptionCreatedV1.class);
        } catch (RuntimeException exception) {
            tryMoveToDeadLetter(record, payload, exception, deliveryAttempt);
            return;
        }

        try {
            eventProcessor.process(event);
        } catch (RuntimeException exception) {
            if (ProcessingFailurePolicy.shouldDeadLetter(
                    exception, deliveryAttempt, properties.getMaxProcessingAttempts())) {
                tryMoveToDeadLetter(record, payload, exception, deliveryAttempt);
            } else {
                LOGGER.warn(
                        "Subscription event {} failed on attempt {}/{} and remains pending for retry",
                        record.getId(),
                        deliveryAttempt,
                        properties.getMaxProcessingAttempts(),
                        exception);
            }
            return;
        }

        try {
            acknowledge(record.getId());
        } catch (RuntimeException exception) {
            LOGGER.error("Unable to acknowledge processed subscription event {}; it remains pending",
                    record.getId(),
                    exception);
        }
    }

    private void tryMoveToDeadLetter(
            MapRecord<String, String, String> record,
            String payload,
            RuntimeException failure,
            long deliveryAttempt) {
        try {
            moveToDeadLetter(record, payload, failure, deliveryAttempt);
        } catch (RuntimeException deadLetterFailure) {
            LOGGER.error(
                    "Unable to dead-letter subscription event {}; it remains pending",
                    record.getId(),
                    deadLetterFailure);
        }
    }

    private void moveToDeadLetter(
            MapRecord<String, String, String> record,
            String payload,
            RuntimeException failure,
            long deliveryAttempt) {
        String sourcePayload = payload;
        if (sourcePayload == null) {
            try {
                sourcePayload = objectMapper.writeValueAsString(record.getValue());
            } catch (JacksonException exception) {
                sourcePayload = record.getValue().toString();
            }
        }
        Map<String, String> deadLetter = Map.of(
                "sourceStreamId", record.getId().getValue(),
                "payload", sourcePayload,
                "error", errorMessage(failure),
                "deliveryAttempt", Long.toString(deliveryAttempt),
                "failedAt", clock.instant().toString());
        streamOperations.add(StreamRecords.newRecord()
                .in(queueRepository.deadLetterStream())
                .ofMap(deadLetter));
        acknowledge(record.getId());
        LOGGER.error("Moved failed subscription event {} to the dead-letter stream", record.getId(), failure);
    }

    private static String errorMessage(RuntimeException failure) {
        String message = failure.getMessage();
        return message == null ? failure.getClass().getSimpleName() : message;
    }

    private void acknowledge(RecordId id) {
        Long acknowledged = streamOperations.acknowledge(
                streams.getPublicSubscriptions(),
                properties.getConsumerGroup(),
                id);
        if (acknowledged == null || acknowledged == 0L) {
            throw new IllegalStateException("Redis did not acknowledge stream record " + id);
        }
    }
}
