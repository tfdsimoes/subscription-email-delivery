package com.tfdsimoes.subscription.prioritysale;

import com.tfdsimoes.subscription.common.redis.RedisStreamProperties;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Repository
class PriorityQueueRepository {

    private static final String ENQUEUE_SCRIPT_SOURCE = """
            if redis.call('SISMEMBER', KEYS[3], ARGV[1]) == 1
                    or redis.call('SISMEMBER', KEYS[4], ARGV[2]) == 1 then
                return 0
            end
            redis.call('ZADD', KEYS[1], 0, ARGV[3])
            redis.call('HSET', KEYS[2], ARGV[3], ARGV[4])
            redis.call('SADD', KEYS[3], ARGV[1])
            redis.call('SADD', KEYS[4], ARGV[2])
            return 1
            """;

    private static final String DEAD_LETTER_SCRIPT_SOURCE = """
            if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
                return 0
            end
            local fields = {}
            for index = 2, #ARGV do
                fields[#fields + 1] = ARGV[index]
            end
            redis.call('XADD', KEYS[1], '*', unpack(fields))
            redis.call('SADD', KEYS[2], ARGV[1])
            return 1
            """;

    private static final String SELECT_WINNER_SCRIPT_SOURCE = """
            local now = redis.call('TIME')
            local minute = string.format('%.0f', math.floor(tonumber(now[1]) / 60))
            local previousMinute = redis.call('GET', KEYS[1])
            if previousMinute and tonumber(previousMinute) >= tonumber(minute) then
                return 0
            end
            local members = redis.call('ZRANGE', KEYS[2], 0, 0)
            if #members == 0 then
                return 0
            end
            local member = members[1]
            local encoded = redis.call('HGET', KEYS[3], member)
            if not encoded then
                return redis.error_reply('priority queue payload is missing')
            end
            local item = cjson.decode(encoded)
            local payload = cjson.encode({
                eventId = ARGV[1],
                occurredAt = ARGV[2],
                winnerId = item.subscriptionId,
                recipientEmail = item.email,
                version = 1
            })
            redis.call('XADD', KEYS[4], '*', 'payload', payload)
            redis.call('ZREM', KEYS[2], member)
            redis.call('HDEL', KEYS[3], member)
            redis.call('SET', KEYS[1], minute)
            return 1
            """;

    private static final DefaultRedisScript<Long> ENQUEUE_SCRIPT =
            new DefaultRedisScript<>(ENQUEUE_SCRIPT_SOURCE, Long.class);
    private static final DefaultRedisScript<Long> DEAD_LETTER_SCRIPT =
            new DefaultRedisScript<>(DEAD_LETTER_SCRIPT_SOURCE, Long.class);
    private static final DefaultRedisScript<Long> SELECT_WINNER_SCRIPT =
            new DefaultRedisScript<>(SELECT_WINNER_SCRIPT_SOURCE, Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final RedisStreamProperties streams;
    private final PrioritySaleProperties properties;
    private final Clock clock;

    PriorityQueueRepository(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            RedisStreamProperties streams,
            PrioritySaleProperties properties,
            Clock clock) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.streams = streams;
        this.properties = properties;
        this.clock = clock;
    }

    boolean enqueue(String eventId, PriorityQueueEntry entry) {
        String encoded;
        try {
            encoded = objectMapper.writeValueAsString(entry);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Unable to serialize priority queue entry", exception);
        }

        Long result = redis.execute(
                ENQUEUE_SCRIPT,
                List.of(queueKey(), payloadKey(), eventIdsKey(), subscriptionIdsKey()),
                eventId,
                entry.subscriptionId(),
                rank(entry),
                encoded);
        if (result == null) {
            throw new IllegalStateException("Redis did not return an enqueue result");
        }
        return result == 1L;
    }

    boolean wasEnqueued(String eventId, String subscriptionId) {
        return Boolean.TRUE.equals(redis.opsForSet().isMember(eventIdsKey(), eventId))
                || Boolean.TRUE.equals(redis.opsForSet().isMember(subscriptionIdsKey(), subscriptionId));
    }

    boolean selectWinnerForCurrentMinute() {
        Instant occurredAt = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        UUID eventId = UUID.randomUUID();

        Long result = redis.execute(
                SELECT_WINNER_SCRIPT,
                List.of(slotKey(), queueKey(), payloadKey(), streams.getWinnerNotifications()),
                eventId.toString(),
                occurredAt.toString());
        if (result == null) {
            throw new IllegalStateException("Redis did not return a winner selection result");
        }
        return result == 1L;
    }

    static String rank(PriorityQueueEntry entry) {
        BigInteger sortableSeconds = BigInteger.valueOf(entry.registrationDate().getEpochSecond())
                .subtract(BigInteger.valueOf(Long.MIN_VALUE));
        return String.format(
                Locale.ROOT,
                "%010d:%020d:%09d:%s",
                Integer.MAX_VALUE - entry.points(),
                sortableSeconds,
                entry.registrationDate().getNano(),
                entry.subscriptionId());
    }

    String queueKey() {
        return properties.getRedisKeyPrefix() + "queue";
    }

    String payloadKey() {
        return properties.getRedisKeyPrefix() + "payloads";
    }

    String eventIdsKey() {
        return properties.getRedisKeyPrefix() + "seen-events";
    }

    String subscriptionIdsKey() {
        return properties.getRedisKeyPrefix() + "seen-subscriptions";
    }

    String deadLetterStream() {
        return properties.getRedisKeyPrefix() + "public-subscriptions:dead-letter";
    }

    boolean addDeadLetter(String sourceStreamId, Map<String, String> fields) {
        List<String> arguments = new ArrayList<>(1 + fields.size() * 2);
        arguments.add(sourceStreamId);
        fields.forEach((key, value) -> {
            arguments.add(key);
            arguments.add(value);
        });
        Long result = redis.execute(
                DEAD_LETTER_SCRIPT,
                List.of(deadLetterStream(), deadLetterIdsKey()),
                arguments.toArray());
        if (result == null) {
            throw new IllegalStateException("Redis did not return a dead-letter result");
        }
        return result == 1L;
    }

    private String slotKey() {
        return properties.getRedisKeyPrefix() + "winner-slot";
    }

    private String deadLetterIdsKey() {
        return properties.getRedisKeyPrefix() + "dead-lettered-source-ids";
    }
}
