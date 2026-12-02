package com.tfdsimoes.subscription.common.events;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/** Common metadata for events whose schema version is encoded in their type and payload. */
public interface VersionedEvent {

    UUID eventId();

    Instant occurredAt();

    @JsonProperty("version")
    int version();
}
