package com.tfdsimoes.subscription.email;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tfdsimoes.subscription.common.redis.RedisStreamProperties;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

class WinnerNotificationStreamConsumerTest {

    private static final String STREAM = "winner-notifications";
    private static final String GROUP = "email-consumers";
    private static final String MEMBER = "email-service";

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings({"unchecked", "rawtypes"})
    private final StreamOperations<String, String, String> streamOperations = mock(StreamOperations.class);
    private final WinnerNotificationProcessor processor = mock(WinnerNotificationProcessor.class);
    private final EmailConsumerProperties properties = new EmailConsumerProperties();
    private final WinnerNotificationStreamConsumer consumer = new WinnerNotificationStreamConsumer(
            redis, new RedisStreamProperties(), properties, processor);

    @AfterEach
    void stopConsumer() {
        consumer.stop();
    }

    @Test
    void createsConsumerGroupAndProcessesNewStreamEntry() throws InterruptedException {
        CountDownLatch processed = new CountDownLatch(1);
        MapRecord<String, String, String> record = record("1720000000010-0");
        when(redis.opsForStream()).thenReturn((StreamOperations) streamOperations);
        when(streamOperations.createGroup(STREAM, ReadOffset.from("0-0"), GROUP)).thenReturn(GROUP);
        when(streamOperations.read(
                any(Consumer.class), any(StreamReadOptions.class), any(StreamOffset[].class)))
                .thenReturn(List.of(), List.of(record), List.of());
        when(streamOperations.pending(
                eq(STREAM), eq(GROUP), any(Range.class), anyLong(), eq(properties.getPendingIdle())))
                .thenReturn(new PendingMessages(GROUP, List.of()));
        org.mockito.Mockito.doAnswer(invocation -> {
            processed.countDown();
            return false;
        }).when(processor).process(record);

        consumer.start();

        org.assertj.core.api.Assertions.assertThat(processed.await(2, TimeUnit.SECONDS)).isTrue();
        consumer.stop();
        verify(streamOperations).createGroup(STREAM, ReadOffset.from("0-0"), GROUP);
        verify(processor).process(record);
    }

    @Test
    void ignoresGroupAlreadyCreatedByAnotherConsumer() {
        when(redis.opsForStream()).thenReturn((StreamOperations) streamOperations);
        when(streamOperations.createGroup(STREAM, ReadOffset.from("0-0"), GROUP))
                .thenThrow(new IllegalStateException("BUSYGROUP Consumer Group name already exists"));

        consumer.ensureGroup(STREAM);

        verify(streamOperations).createGroup(STREAM, ReadOffset.from("0-0"), GROUP);
    }

    @Test
    void claimsPendingEntryAbandonedByAnotherMember() {
        when(redis.opsForStream()).thenReturn((StreamOperations) streamOperations);
        RecordId id = RecordId.of("1720000000011-0");
        PendingMessage pendingMessage = new PendingMessage(
                id, Consumer.from(GROUP, "previous-member"), Duration.ofMinutes(2), 3);
        when(streamOperations.pending(
                eq(STREAM), eq(GROUP), any(Range.class), anyLong(), eq(properties.getPendingIdle())))
                .thenReturn(new PendingMessages(GROUP, List.of(pendingMessage)));
        MapRecord<String, String, String> claimed = record(id.getValue());
        when(streamOperations.claim(eq(STREAM), eq(GROUP), eq(MEMBER), eq(properties.getPendingIdle()), any()))
                .thenReturn(List.of(claimed));

        List<MapRecord<String, String, String>> result = consumer.claimAbandoned(STREAM);

        org.assertj.core.api.Assertions.assertThat(result).containsExactly(claimed);
        verify(streamOperations).claim(
                eq(STREAM), eq(GROUP), eq(MEMBER), eq(properties.getPendingIdle()), any());
    }

    @Test
    void rejectsNonPositivePendingIdle() {
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> properties.setPendingIdle(Duration.ZERO));
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
                .isThrownBy(() -> properties.setPendingIdle(Duration.ofSeconds(-1)));
    }

    private MapRecord<String, String, String> record(String id) {
        return StreamRecords.newRecord()
                .in(STREAM)
                .withId(RecordId.of(id))
                .ofMap(Map.of("payload", "{}"));
    }
}
