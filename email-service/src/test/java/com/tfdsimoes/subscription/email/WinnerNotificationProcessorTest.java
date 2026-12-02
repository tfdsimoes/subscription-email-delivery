package com.tfdsimoes.subscription.email;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tfdsimoes.subscription.common.events.WinnerNotificationRequestedV1;
import com.tfdsimoes.subscription.common.redis.RedisStreamEventSerializer;
import com.tfdsimoes.subscription.common.redis.RedisStreamProperties;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class WinnerNotificationProcessorTest {

    private static final String STREAM = "winner-notifications";
    private static final String GROUP = "email-consumers";
    private static final UUID EVENT_ID = UUID.fromString("6e12f40e-91bb-44f4-96bb-71c579d1210a");

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    @SuppressWarnings({"unchecked", "rawtypes"})
    private final StreamOperations<String, Object, Object> streamOperations =
            mock(StreamOperations.class);
    private final WinnerNotificationDelivery delivery = mock(WinnerNotificationDelivery.class);
    private final RedisStreamEventSerializer serializer =
            new RedisStreamEventSerializer(JsonMapper.builder().build());
    private EmailConsumerProperties consumerProperties;
    private WinnerNotificationProcessor processor;

    @BeforeEach
    void setUp() {
        RedisStreamProperties streams = new RedisStreamProperties();
        consumerProperties = new EmailConsumerProperties();
        when(redis.opsForValue()).thenReturn(values);
        when(redis.opsForStream()).thenReturn(streamOperations);
        when(streamOperations.acknowledge(eq(STREAM), eq(GROUP), any(RecordId.class))).thenReturn(1L);
        processor = new WinnerNotificationProcessor(redis, streams, consumerProperties, serializer, delivery);
    }

    @Test
    void deliversAndAcknowledgesValidEvent(CapturedOutput output) {
        when(values.setIfAbsent(anyString(), anyString())).thenReturn(true);
        MapRecord<String, String, String> record = record(validPayload(), "1720000000000-0");
        processor = new WinnerNotificationProcessor(
                redis, new RedisStreamProperties(), consumerProperties, serializer, new WinnerNotificationDelivery());

        processor.process(record);

        verify(streamOperations).acknowledge(STREAM, GROUP, record.getId());
        org.assertj.core.api.Assertions.assertThat(output.getOut())
                .contains(EVENT_ID.toString(), "winner-42", "winner@example.test");
    }

    @Test
    void acknowledgesDuplicateWithoutDeliveringAgain() {
        when(values.setIfAbsent(anyString(), anyString())).thenReturn(false);
        MapRecord<String, String, String> record = record(validPayload(), "1720000000001-0");

        processor.process(record);

        verify(delivery, never()).deliver(any());
        verify(streamOperations).acknowledge(STREAM, GROUP, record.getId());
    }

    @Test
    void malformedPayloadIsRetriedThenDeadLetteredAndAcknowledged() {
        consumerProperties.setMaxDeliveryAttempts(1);
        when(values.increment(anyString())).thenReturn(1L);
        MapRecord<String, String, String> record = record("{not-json", "1720000000002-0");

        processor.process(record);

        verify(delivery, never()).deliver(any());
        verify(streamOperations).add(any());
        verify(streamOperations).acknowledge(STREAM, GROUP, record.getId());
    }

    @Test
    void leavesFailedDeliveryPendingUntilRetryLimitThenDeadLetters() {
        consumerProperties.setMaxDeliveryAttempts(2);
        when(values.setIfAbsent(anyString(), anyString())).thenReturn(true, true);
        when(values.increment(anyString())).thenReturn(1L, 2L);
        org.mockito.Mockito.doThrow(new IllegalStateException("temporary delivery failure"))
                .when(delivery).deliver(any());
        MapRecord<String, String, String> record = record(validPayload(), "1720000000003-0");

        processor.process(record);
        verify(streamOperations, never()).acknowledge(STREAM, GROUP, record.getId());
        verify(streamOperations, never()).add(any());

        processor.process(record);

        verify(streamOperations).add(any());
        verify(streamOperations).acknowledge(STREAM, GROUP, record.getId());
    }

    private MapRecord<String, String, String> record(String payload, String id) {
        return StreamRecords.newRecord()
                .in(STREAM)
                .withId(RecordId.of(id))
                .ofMap(Map.of("payload", payload));
    }

    private String validPayload() {
        return new String(serializer.serialize(new WinnerNotificationRequestedV1(
                EVENT_ID, Instant.parse("2026-12-02T19:00:00Z"), "winner-42", "winner@example.test")),
                java.nio.charset.StandardCharsets.UTF_8);
    }
}
