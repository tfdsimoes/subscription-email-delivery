package com.tfdsimoes.subscription.prioritysale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;

import com.tfdsimoes.subscription.common.events.PublicSubscriptionCreatedV1;
import com.tfdsimoes.subscription.common.events.WinnerNotificationRequestedV1;
import com.tfdsimoes.subscription.common.redis.RedisStreamEventSerializer;
import com.tfdsimoes.subscription.common.redis.RedisStreamProperties;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.web.client.ResourceAccessException;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

@Testcontainers(disabledWithoutDocker = true)
class PriorityQueueRedisIntegrationTest {

    @Container
    private static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redis;
    private PriorityQueueRepository repository;
    private RedisStreamEventSerializer eventSerializer;

    @BeforeAll
    static void connectToRedis() {
        RedisStandaloneConfiguration configuration =
                new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379));
        connectionFactory = new LettuceConnectionFactory(configuration);
        connectionFactory.afterPropertiesSet();
        redis = new StringRedisTemplate(connectionFactory);
        redis.afterPropertiesSet();
    }

    @AfterAll
    static void closeRedisConnection() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @BeforeEach
    void setUp() {
        redis.getConnectionFactory().getConnection().serverCommands().flushDb();
        RedisStreamProperties streams = new RedisStreamProperties();
        PrioritySaleProperties properties = new PrioritySaleProperties();
        properties.setRedisKeyPrefix("priority-sale-test:");
        repository = new PriorityQueueRepository(
                redis,
                JsonMapper.builder().build(),
                streams,
                properties,
                Clock.fixed(Instant.parse("2026-12-02T19:00:10Z"), ZoneOffset.UTC));
        eventSerializer = new RedisStreamEventSerializer(JsonMapper.builder().build());
    }

    @Test
    void duplicateEventsAndSubscriptionsAreIdempotentlyQueued() {
        PriorityQueueEntry entry = entry("subscription-1", "person@example.com", 10, "2024-01-01T00:00:00Z");

        assertThat(repository.enqueue("event-1", entry)).isTrue();
        assertThat(repository.enqueue("event-1", entry)).isFalse();
        assertThat(repository.enqueue("event-2", entry)).isFalse();

        assertThat(redis.opsForZSet().size(repository.queueKey())).isEqualTo(1);
    }

    @Test
    void atomicallySelectsHighestPriorityWinnerAtMostOncePerMinute() {
        repository.enqueue("event-low", entry("subscription-low", "low@example.com", 5, "2024-01-01T00:00:00Z"));
        repository.enqueue("event-high", entry("subscription-high", "high@example.com", 50, "2024-01-02T00:00:00Z"));

        assertThat(repository.selectWinnerForCurrentMinute()).isTrue();
        assertThat(newRepositoryReplica().selectWinnerForCurrentMinute()).isFalse();

        List<MapRecord<String, Object, Object>> records =
                redis.opsForStream().range("winner-notifications", Range.unbounded());
        assertThat(records).hasSize(1);
        WinnerNotificationRequestedV1 winner = eventSerializer.deserialize(
                records.getFirst().getValue().get("payload").toString().getBytes(StandardCharsets.UTF_8),
                WinnerNotificationRequestedV1.class);
        assertThat(winner.winnerId()).isEqualTo("subscription-high");
        assertThat(winner.recipientEmail()).isEqualTo("high@example.com");
        assertThat(winner.eventId()).isNotNull();
        assertThat(redis.opsForZSet().size(repository.queueKey())).isEqualTo(1);
    }

    @Test
    void emptyQueueDoesNotConsumeTheMinuteSlot() {
        assertThat(repository.selectWinnerForCurrentMinute()).isFalse();
        repository.enqueue("event-1", entry("subscription-1", "person@example.com", 10, "2024-01-01T00:00:00Z"));

        assertThat(repository.selectWinnerForCurrentMinute()).isTrue();
    }

    @Test
    void failedLoyaltyLookupRemainsPendingAndIsAcknowledgedAfterSuccessfulRetry() throws InterruptedException {
        RedisStreamProperties streams = new RedisStreamProperties();
        PrioritySaleProperties properties = new PrioritySaleProperties();
        properties.setRedisKeyPrefix("priority-sale-test:");
        properties.setPendingIdleTime(Duration.ofMillis(1));
        AtomicInteger lookups = new AtomicInteger();
        LoyaltyProfileClient loyaltyClient = email -> {
            if (lookups.getAndIncrement() == 0) {
                throw new ResourceAccessException("offline");
            }
            return new LoyaltyProfile(email, 9, Instant.parse("2024-01-01T00:00:00Z"));
        };
        SubscriptionStreamConsumer consumer = consumer(streams, properties, loyaltyClient);
        consumer.createConsumerGroup();
        PublicSubscriptionCreatedV1 event = new PublicSubscriptionCreatedV1(
                UUID.fromString("123e4567-e89b-12d3-a456-426614174001"),
                Instant.parse("2024-01-02T00:00:00Z"),
                "subscription-retry",
                "retry@example.com");
        redis.opsForStream().add(
                streams.getPublicSubscriptions(),
                Map.of("payload", new String(eventSerializer.serialize(event), StandardCharsets.UTF_8)));

        consumer.poll();
        assertThat(redis.opsForStream().pending(
                        streams.getPublicSubscriptions(), properties.getConsumerGroup()).getTotalPendingMessages())
                .isEqualTo(1);

        Thread.sleep(10);
        consumer.poll();

        assertThat(redis.opsForStream().pending(
                        streams.getPublicSubscriptions(), properties.getConsumerGroup()).getTotalPendingMessages())
                .isZero();
        assertThat(redis.opsForZSet().size(repository.queueKey())).isEqualTo(1);
        assertThat(lookups).hasValue(2);
    }

    @Test
    void exhaustsBoundedRetriesToDeadLetterAndAcknowledge() throws InterruptedException {
        RedisStreamProperties streams = new RedisStreamProperties();
        PrioritySaleProperties properties = new PrioritySaleProperties();
        properties.setRedisKeyPrefix("priority-sale-test:");
        properties.setPendingIdleTime(Duration.ofMillis(1));
        properties.setMaxProcessingAttempts(2);
        SubscriptionStreamConsumer consumer = consumer(streams, properties, email -> {
            throw new ResourceAccessException("unavailable");
        });
        consumer.createConsumerGroup();
        PublicSubscriptionCreatedV1 event = new PublicSubscriptionCreatedV1(
                UUID.fromString("123e4567-e89b-12d3-a456-426614174002"),
                Instant.parse("2024-01-02T00:00:00Z"),
                "subscription-exhausted",
                "exhausted@example.com");
        redis.opsForStream().add(
                streams.getPublicSubscriptions(),
                Map.of("payload", new String(eventSerializer.serialize(event), StandardCharsets.UTF_8)));

        consumer.poll();
        assertThat(redis.opsForStream().pending(
                        streams.getPublicSubscriptions(), properties.getConsumerGroup()).getTotalPendingMessages())
                .isEqualTo(1);

        Thread.sleep(10);
        consumer.poll();

        assertThat(redis.opsForStream().pending(
                        streams.getPublicSubscriptions(), properties.getConsumerGroup()).getTotalPendingMessages())
                .isZero();
        assertThat(redis.opsForStream().size(repository.deadLetterStream())).isEqualTo(1);
        assertThat(redis.opsForZSet().size(repository.queueKey())).isZero();
    }

    @Test
    void malformedStreamEventIsWrittenToDeadLetterBeforeAcknowledgement() {
        RedisStreamProperties streams = new RedisStreamProperties();
        PrioritySaleProperties properties = new PrioritySaleProperties();
        properties.setRedisKeyPrefix("priority-sale-test:");
        SubscriptionStreamConsumer consumer = consumer(streams, properties, email -> null);
        consumer.createConsumerGroup();
        redis.opsForStream().add(streams.getPublicSubscriptions(), Map.of("payload", "{invalid-json"));

        consumer.poll();

        assertThat(redis.opsForStream().pending(
                        streams.getPublicSubscriptions(), properties.getConsumerGroup()).getTotalPendingMessages())
                .isZero();
        assertThat(redis.opsForStream().size(repository.deadLetterStream())).isEqualTo(1);
    }

    @Test
    void deadLetterReplayAfterAcknowledgementFailureDoesNotAppendDuplicates() throws InterruptedException {
        RedisStreamProperties streams = new RedisStreamProperties();
        PrioritySaleProperties properties = new PrioritySaleProperties();
        properties.setRedisKeyPrefix("priority-sale-test:");
        StreamOperations<String, String, String> streamOperations = spy(redis.opsForStream());
        doThrow(new RedisSystemException("simulated acknowledgement failure", new IllegalStateException()))
                .doCallRealMethod()
                .when(streamOperations)
                .acknowledge(anyString(), anyString(), any(RecordId[].class));
        StringRedisTemplate redisSpy = spy(redis);
        doReturn(streamOperations).when(redisSpy).opsForStream();

        SubscriptionStreamConsumer consumer = consumer(redisSpy, streams, properties, email -> null);
        consumer.createConsumerGroup();
        redis.opsForStream().add(streams.getPublicSubscriptions(), Map.of("payload", "{invalid-json"));

        consumer.poll();
        assertThat(redis.opsForStream().size(repository.deadLetterStream())).isEqualTo(1);
        assertThat(redis.opsForStream().pending(
                        streams.getPublicSubscriptions(), properties.getConsumerGroup()).getTotalPendingMessages())
                .isEqualTo(1);

        Thread.sleep(10);
        consumer.poll();

        assertThat(redis.opsForStream().size(repository.deadLetterStream())).isEqualTo(1);
        assertThat(redis.opsForStream().pending(
                        streams.getPublicSubscriptions(), properties.getConsumerGroup()).getTotalPendingMessages())
                .isZero();
    }

    private SubscriptionStreamConsumer consumer(
            RedisStreamProperties streams,
            PrioritySaleProperties properties,
            LoyaltyProfileClient loyaltyClient) {
        return consumer(redis, streams, properties, loyaltyClient);
    }

    private SubscriptionStreamConsumer consumer(
            StringRedisTemplate redisTemplate,
            RedisStreamProperties streams,
            PrioritySaleProperties properties,
            LoyaltyProfileClient loyaltyClient) {
        return new SubscriptionStreamConsumer(
                redisTemplate,
                streams,
                properties,
                eventSerializer,
                JsonMapper.builder().build(),
                new SubscriptionEventProcessor(loyaltyClient, repository),
                repository,
                Clock.fixed(Instant.parse("2026-12-02T19:00:10Z"), ZoneOffset.UTC));
    }

    private PriorityQueueRepository newRepositoryReplica() {
        PrioritySaleProperties properties = new PrioritySaleProperties();
        properties.setRedisKeyPrefix("priority-sale-test:");
        return new PriorityQueueRepository(
                redis,
                JsonMapper.builder().build(),
                new RedisStreamProperties(),
                properties,
                Clock.fixed(Instant.parse("2026-12-02T19:00:10Z"), ZoneOffset.UTC));
    }

    private static PriorityQueueEntry entry(String id, String email, int points, String registeredAt) {
        return new PriorityQueueEntry(id, email, points, Instant.parse(registeredAt));
    }
}
