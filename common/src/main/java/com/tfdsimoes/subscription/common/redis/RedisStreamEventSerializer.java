package com.tfdsimoes.subscription.common.redis;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.tfdsimoes.subscription.common.events.VersionedEvent;
import java.util.Objects;

/** JSON serialization for versioned stream events, using the application's configured mapper. */
public class RedisStreamEventSerializer {

    private final ObjectMapper objectMapper;

    public RedisStreamEventSerializer(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    public byte[] serialize(VersionedEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        try {
            return objectMapper.writeValueAsBytes(event);
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Unable to serialize stream event", exception);
        }
    }

    public <T extends VersionedEvent> T deserialize(byte[] payload, Class<T> eventType) {
        Objects.requireNonNull(payload, "payload must not be null");
        Objects.requireNonNull(eventType, "eventType must not be null");
        if (payload.length == 0) {
            throw new IllegalArgumentException("payload must not be empty");
        }
        try {
            JsonNode document = objectMapper.readTree(payload);
            T event = objectMapper.treeToValue(document, eventType);
            int payloadVersion = document.path("version").asInt(-1);
            if (payloadVersion != event.version()) {
                throw new IllegalArgumentException("Event version " + payloadVersion
                        + " does not match " + eventType.getSimpleName() + " version " + event.version());
            }
            return event;
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Unable to deserialize stream event as " + eventType.getSimpleName(),
                    exception);
        }
    }
}
