package com.tfdsimoes.subscription.common.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import tools.jackson.databind.json.JsonMapper;
import com.tfdsimoes.subscription.common.redis.RedisStreamEventSerializer;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VersionedEventTest {

    private final RedisStreamEventSerializer serializer =
            new RedisStreamEventSerializer(JsonMapper.builder().build());

    @Test
    void streamEventsRoundTripWithExplicitVersion() {
        var expected = new PublicSubscriptionCreatedV1(
                UUID.randomUUID(), Instant.parse("2026-01-02T03:04:05Z"), "sub-123", "subscriber@example.test");

        byte[] payload = serializer.serialize(expected);
        var actual = serializer.deserialize(payload, PublicSubscriptionCreatedV1.class);

        assertThat(actual).isEqualTo(expected);
        assertThat(new String(payload, java.nio.charset.StandardCharsets.UTF_8)).contains("\"version\":1");
    }

    @Test
    void rejectsUnsupportedPayloadVersion() {
        var event = new PublicSubscriptionCreatedV1(
                UUID.randomUUID(), Instant.parse("2026-01-02T03:04:05Z"), "sub-123", "subscriber@example.test");
        byte[] payload = new String(serializer.serialize(event), java.nio.charset.StandardCharsets.UTF_8)
                .replace("\"version\":1", "\"version\":2")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);

        assertThatThrownBy(() -> serializer.deserialize(payload, PublicSubscriptionCreatedV1.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not match");
    }

    @Test
    void rejectsIncompleteEventContracts() {
        assertThatThrownBy(() -> new WinnerNotificationRequestedV1(
                UUID.randomUUID(), Instant.now(), " ", "winner@example.test"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("winnerId");
    }
}
