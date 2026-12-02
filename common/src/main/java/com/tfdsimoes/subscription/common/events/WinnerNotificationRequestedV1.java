package com.tfdsimoes.subscription.common.events;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Version 1 event requesting delivery of a winner notification. */
public record WinnerNotificationRequestedV1(
        UUID eventId,
        Instant occurredAt,
        String winnerId,
        String recipientEmail) implements VersionedEvent {

    public WinnerNotificationRequestedV1 {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        requireText(winnerId, "winnerId");
        requireText(recipientEmail, "recipientEmail");
    }

    @Override
    public int version() {
        return 1;
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
