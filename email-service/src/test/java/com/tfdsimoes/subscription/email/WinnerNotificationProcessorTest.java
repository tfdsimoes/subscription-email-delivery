package com.tfdsimoes.subscription.email;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tfdsimoes.subscription.common.events.WinnerNotificationRequestedV1;
import com.tfdsimoes.subscription.common.redis.RedisStreamEventSerializer;
import com.tfdsimoes.subscription.common.redis.RedisStreamProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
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
import org.springframework.data.redis.core.script.DefaultRedisScript;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class WinnerNotificationProcessorTest {

    private static final String STREAM = "winner-notifications";
    private static final String GROUP = "email-consumers";
    private static final UUID EVENT_ID = UUID.fromString("6e12f40e-91bb-44f4-96bb-71c579d1210a");

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    @SuppressWarnings({"unchecked", "rawtypes"})
    private final StreamOperations<String, Object, Object> streamOperations = mock(StreamOperations.class);
    private final WinnerNotificationDelivery delivery = mock(WinnerNotificationDelivery.class);
    private final RedisStreamEventSerializer serializer =
            new RedisStreamEventSerializer(JsonMapper.builder().build());
    private EmailConsumerProperties consumerProperties;
    private WinnerNotificationProcessor processor;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        when(redis.opsForStream()).thenReturn(streamOperations);
        when(redis.hasKey(anyString())).thenReturn(false);
        when(redis.getExpire(anyString(), eq(TimeUnit.MILLISECONDS))).thenReturn(0L);
        when(redis.expire(anyString(), any(Duration.class))).thenReturn(true);
        when(streamOperations.acknowledge(eq(STREAM), eq(GROUP), any(RecordId.class))).thenReturn(1L);
        consumerProperties = new EmailConsumerProperties();
        processor = new WinnerNotificationProcessor(
                redis, new RedisStreamProperties(), consumerProperties, serializer, delivery);
    }

    @Test
    void deliversAndAcknowledgesWithoutLoggingRecipientEmail(CapturedOutput output) {
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        MapRecord<String, String, String> record = record(validPayload(), "1720000000000-0");
        processor = new WinnerNotificationProcessor(
                redis, new RedisStreamProperties(), consumerProperties, serializer, new WinnerNotificationDelivery());

        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isTrue();

        verify(values).set(anyString(), eq("completed"), eq(consumerProperties.getProcessedEventTtl()));
        verify(streamOperations).acknowledge(STREAM, GROUP, record.getId());
        org.assertj.core.api.Assertions.assertThat(output.getOut())
                .contains(EVENT_ID.toString(), "winner-42")
                .doesNotContain("winner@example.test");
    }

    @Test
    void acknowledgesCompletedDuplicateWithoutDeliveringAgain() {
        when(values.get(anyString())).thenReturn("completed");
        MapRecord<String, String, String> record = record(validPayload(), "1720000000001-0");

        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isTrue();

        verify(delivery, never()).deliver(any());
        verify(streamOperations).acknowledge(STREAM, GROUP, record.getId());
    }

    @Test
    void malformedPayloadIsDeadLetteredWithoutLoggingPayloadOrExceptionText() {
        consumerProperties.setMaxDeliveryAttempts(1);
        when(values.increment(anyString())).thenReturn(1L);
        when(redis.execute(any(DefaultRedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn("1720000000002-0");
        MapRecord<String, String, String> record = record("{private-fragment", "1720000000002-0");

        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isTrue();

        verify(delivery, never()).deliver(any());
        verify(redis).execute(any(DefaultRedisScript.class), anyList(), any(), any(), any(), any(), any());
    }

    @Test
    void backsOffBetweenPendingDeliveryAttempts(CapturedOutput output) {
        consumerProperties.setMaxDeliveryAttempts(3);
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        when(values.increment(anyString())).thenReturn(1L);
        when(redis.getExpire(anyString(), eq(TimeUnit.MILLISECONDS))).thenReturn(0L, 500L);
        doThrow(new IllegalStateException("private exception text")).when(delivery).deliver(any());
        MapRecord<String, String, String> record = record(validPayload(), "1720000000003-0");

        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isFalse();
        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isFalse();

        verify(values).set(retryAfterKey(record), "1", Duration.ofSeconds(1));
        verify(redis).expire(
                "subscription:email:retry:" + STREAM + ":" + record.getId().getValue(),
                consumerProperties.getRetryStateTtl());
        verify(values).increment(anyString());
        verify(streamOperations, never()).acknowledge(STREAM, GROUP, record.getId());
        org.assertj.core.api.Assertions.assertThat(output.getOut())
                .doesNotContain("private exception text", "{not-json");
    }

    @Test
    void appliesFallbackBackoffWhenRetryCounterExpireReturnsFalse(CapturedOutput output) {
        MapRecord<String, String, String> record = record(validPayload(), "1720000000007-0");
        prepareDeliveryFailure(record);
        when(redis.expire(
                "subscription:email:retry:" + STREAM + ":" + record.getId().getValue(),
                consumerProperties.getRetryStateTtl())).thenReturn(false);

        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isFalse();

        verify(values).set(
                "subscription:email:retry:" + STREAM + ":" + record.getId().getValue(),
                "1",
                consumerProperties.getRetryStateTtl());
        verify(values).set(retryAfterKey(record), "1", consumerProperties.getRetryMaxBackoff());
        verify(streamOperations, never()).acknowledge(STREAM, GROUP, record.getId());
        verify(redis, never()).execute(any(DefaultRedisScript.class), anyList(), any(), any(), any(), any(), any());
        org.assertj.core.api.Assertions.assertThat(output.getOut())
                .contains("retry-counter TTL was not applied", "applying a safe retry delay")
                .doesNotContain("private exception text");
    }

    @Test
    void appliesFallbackBackoffWhenRetryCounterExpireThrows(CapturedOutput output) {
        MapRecord<String, String, String> record = record(validPayload(), "1720000000008-0");
        prepareDeliveryFailure(record);
        when(redis.expire(
                "subscription:email:retry:" + STREAM + ":" + record.getId().getValue(),
                consumerProperties.getRetryStateTtl()))
                .thenThrow(new IllegalStateException("private TTL failure"));

        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isFalse();

        verify(values).set(
                "subscription:email:retry:" + STREAM + ":" + record.getId().getValue(),
                "1",
                consumerProperties.getRetryStateTtl());
        verify(values).set(retryAfterKey(record), "1", consumerProperties.getRetryMaxBackoff());
        verify(streamOperations, never()).acknowledge(STREAM, GROUP, record.getId());
        org.assertj.core.api.Assertions.assertThat(output.getOut())
                .contains("could not apply retry-counter TTL", "applying a safe retry delay")
                .doesNotContain("private TTL failure");
    }

    @Test
    void ackFailureAfterSuccessfulDeliveryDoesNotCountAsDeliveryFailure() {
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        when(values.get(anyString())).thenReturn(null, "completed");
        when(streamOperations.acknowledge(eq(STREAM), eq(GROUP), any(RecordId.class))).thenReturn(null, 1L);
        MapRecord<String, String, String> record = record(validPayload(), "1720000000004-0");

        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isFalse();
        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isTrue();

        verify(delivery).deliver(any(WinnerNotificationRequestedV1.class));
        verify(values, never()).increment(anyString());
        verify(streamOperations, org.mockito.Mockito.times(2))
                .acknowledge(STREAM, GROUP, record.getId());
    }

    @Test
    void failedProcessingMarkerCleanupCannotCauseUndeliveredEventToBeAcked() {
        when(values.get(anyString())).thenReturn(null, "processing");
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        when(values.increment(anyString())).thenReturn(1L);
        when(redis.delete(anyString())).thenThrow(new IllegalStateException("private exception text"));
        doThrow(new IllegalStateException("private exception text")).when(delivery).deliver(any());
        MapRecord<String, String, String> record = record(validPayload(), "1720000000005-0");

        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isFalse();
        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isFalse();

        verify(streamOperations, never()).acknowledge(STREAM, GROUP, record.getId());
        verify(values).increment(anyString());
    }

    @Test
    void deadLetterIsNotEmittedTwiceWhenAcknowledgmentMustBeRetried() {
        consumerProperties.setMaxDeliveryAttempts(1);
        when(values.increment(anyString())).thenReturn(1L);
        when(redis.execute(any(DefaultRedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn("1720000000006-0");
        when(redis.hasKey(anyString())).thenReturn(false, true);
        when(streamOperations.acknowledge(eq(STREAM), eq(GROUP), any(RecordId.class))).thenReturn(null, 1L);
        MapRecord<String, String, String> record = record("{invalid", "1720000000006-0");

        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isFalse();
        org.assertj.core.api.Assertions.assertThat(processor.process(record)).isTrue();

        verify(redis).execute(any(DefaultRedisScript.class), anyList(), any(), any(), any(), any(), any());
        verify(streamOperations, org.mockito.Mockito.times(2))
                .acknowledge(STREAM, GROUP, record.getId());
        verify(values, org.mockito.Mockito.times(1)).increment(anyString());
    }

    private MapRecord<String, String, String> record(String payload, String id) {
        return StreamRecords.newRecord()
                .in(STREAM)
                .withId(RecordId.of(id))
                .ofMap(Map.of("payload", payload));
    }

    private String retryAfterKey(MapRecord<String, String, String> record) {
        return "subscription:email:retry-after:" + STREAM + ":" + record.getId().getValue();
    }

    private void prepareDeliveryFailure(MapRecord<String, String, String> record) {
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        when(values.increment(anyString())).thenReturn(1L);
        doThrow(new IllegalStateException("private exception text")).when(delivery).deliver(any());
    }

    private String validPayload() {
        return new String(serializer.serialize(new WinnerNotificationRequestedV1(
                EVENT_ID, Instant.parse("2026-12-02T19:00:00Z"), "winner-42", "winner@example.test")),
                java.nio.charset.StandardCharsets.UTF_8);
    }
}
