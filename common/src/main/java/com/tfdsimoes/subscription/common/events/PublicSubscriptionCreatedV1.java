package com.tfdsimoes.subscription.common.events;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Version 1 event published when a public subscription is created. */
public record PublicSubscriptionCreatedV1(
        UUID eventId,
        Instant occurredAt,
        String subscriptionId,
        String email) implements VersionedEvent {

    public PublicSubscriptionCreatedV1 {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        requireText(subscriptionId, "subscriptionId");
        requireText(email, "email");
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
