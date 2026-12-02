package com.tfdsimoes.subscription.prioritysale;

import java.time.Instant;
import java.util.Objects;

public record PriorityQueueEntry(String subscriptionId, String email, int points, Instant registrationDate) {

    public PriorityQueueEntry {
        if (subscriptionId == null || subscriptionId.isBlank()) {
            throw new IllegalArgumentException("subscriptionId must not be blank");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email must not be blank");
        }
        if (points < 0) {
            throw new IllegalArgumentException("points must not be negative");
        }
        Objects.requireNonNull(registrationDate, "registrationDate must not be null");
    }
}
