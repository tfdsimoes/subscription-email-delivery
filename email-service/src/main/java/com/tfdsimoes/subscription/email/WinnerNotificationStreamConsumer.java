package com.tfdsimoes.subscription.email;

import com.tfdsimoes.subscription.common.redis.RedisStreamProperties;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Headless Redis consumer that first drains this member's pending entries, then reads new entries. */
@Component
public class WinnerNotificationStreamConsumer implements SmartLifecycle {

    private static final Logger LOGGER = LoggerFactory.getLogger(WinnerNotificationStreamConsumer.class);
    private static final int BATCH_SIZE = 10;
    private static final Duration ERROR_PAUSE = Duration.ofMillis(500);

    private final StringRedisTemplate redis;
    private final RedisStreamProperties streams;
    private final EmailConsumerProperties properties;
    private final WinnerNotificationProcessor processor;
    private final AtomicBoolean running = new AtomicBoolean();
    private Thread worker;

    public WinnerNotificationStreamConsumer(
            StringRedisTemplate redis,
            RedisStreamProperties streams,
            EmailConsumerProperties properties,
            WinnerNotificationProcessor processor) {
        this.redis = redis;
        this.streams = streams;
        this.properties = properties;
        this.processor = processor;
    }

    @Override
    public synchronized void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        worker = new Thread(this::consume, "winner-notification-consumer");
        worker.setDaemon(false);
        worker.start();
    }

    private void consume() {
        String stream = streams.getWinnerNotifications();
        Consumer consumer = Consumer.from(properties.getGroup(), properties.getMember());
        boolean groupCreated = false;
        try {
            while (running.get()) {
                try {
                    if (!groupCreated) {
                        ensureGroup(stream);
                        groupCreated = true;
                    }
                    List<MapRecord<String, String, String>> records = readPending(stream, consumer);
                    if (records.isEmpty()) {
                        records = claimAbandoned(stream);
                    }
                    if (!records.isEmpty()) {
                        boolean acknowledged = false;
                        for (MapRecord<String, String, String> record : records) {
                            acknowledged |= processor.process(record);
                        }
                        if (acknowledged) {
                            continue;
                        }
                    }
                    if (running.get()) {
                        records = streamOperations().read(
                                consumer,
                                StreamReadOptions.empty().count(BATCH_SIZE).block(Duration.ofSeconds(1)),
                                StreamOffset.create(stream, ReadOffset.lastConsumed()));
                        if (records != null) {
                            records.forEach(processor::process);
                        }
                    }
                } catch (RuntimeException exception) {
                    if (running.get()) {
                        LOGGER.warn("Redis error in winner notification consumer; retrying");
                        pauseAfterError();
                    }
                }
            }
        } finally {
            running.set(false);
        }
    }

    void ensureGroup(String stream) {
        try {
            streamOperations().createGroup(stream, ReadOffset.from("0-0"), properties.getGroup());
        } catch (RuntimeException exception) {
            if (!String.valueOf(exception.getMessage()).contains("BUSYGROUP")) {
                throw exception;
            }
        }
    }

    List<MapRecord<String, String, String>> readPending(String stream, Consumer consumer) {
        List<MapRecord<String, String, String>> records = streamOperations().read(
                consumer,
                StreamReadOptions.empty().count(BATCH_SIZE),
                StreamOffset.create(stream, ReadOffset.from("0")));
        return records == null ? List.of() : records;
    }

    List<MapRecord<String, String, String>> claimAbandoned(String stream) {
        List<PendingMessage> pending = streamOperations().pending(
                        stream, properties.getGroup(), Range.unbounded(), BATCH_SIZE, properties.getPendingIdle())
                .toList();
        if (pending.isEmpty()) {
            return List.of();
        }
        RecordId[] recordIds = pending.stream().map(PendingMessage::getId).toArray(RecordId[]::new);
        List<MapRecord<String, String, String>> claimed = streamOperations().claim(
                stream, properties.getGroup(), properties.getMember(), properties.getPendingIdle(), recordIds);
        return claimed == null ? List.of() : claimed;
    }

    private void pauseAfterError() {
        try {
            Thread.sleep(ERROR_PAUSE);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            running.set(false);
        }
    }

    @SuppressWarnings("unchecked")
    private StreamOperations<String, String, String> streamOperations() {
        // StringRedisTemplate applies String serializers while its stream API defaults fields to Object.
        return redis.opsForStream();
    }

    @Override
    public synchronized void stop() {
        if (running.compareAndSet(true, false) && worker != null) {
            worker.interrupt();
            try {
                worker.join(Duration.ofSeconds(3).toMillis());
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public boolean isAutoStartup() {
        return true;
    }
}
