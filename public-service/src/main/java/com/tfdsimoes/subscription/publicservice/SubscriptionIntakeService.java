package com.tfdsimoes.subscription.publicservice;

import com.tfdsimoes.subscription.common.events.PublicSubscriptionCreatedV1;
import com.tfdsimoes.subscription.common.redis.RedisStreamEventSerializer;
import com.tfdsimoes.subscription.common.redis.RedisStreamProperties;
import com.tfdsimoes.subscription.common.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class SubscriptionIntakeService {

    private static final String EVENT_PAYLOAD_FIELD = "payload";

    private final StringRedisTemplate redisTemplate;
    private final RedisStreamProperties streamProperties;
    private final RedisStreamEventSerializer eventSerializer;

    public SubscriptionIntakeService(
            StringRedisTemplate redisTemplate,
            RedisStreamProperties streamProperties,
            RedisStreamEventSerializer eventSerializer) {
        this.redisTemplate = redisTemplate;
        this.streamProperties = streamProperties;
        this.eventSerializer = eventSerializer;
    }

    public String accept(String email) {
        String subscriptionId = UUID.randomUUID().toString();
        var event = new PublicSubscriptionCreatedV1(UUID.randomUUID(), Instant.now(), subscriptionId, email);
        String payload = new String(eventSerializer.serialize(event), StandardCharsets.UTF_8);
        RecordId recordId;
        try {
            recordId = redisTemplate.opsForStream().add(
                    streamProperties.getPublicSubscriptions(),
                    Map.of(EVENT_PAYLOAD_FIELD, payload));
        } catch (DataAccessException exception) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "subscription_queue_unavailable",
                    "Subscription unavailable", "The subscription could not be accepted because the queue is unavailable.");
        }
        if (recordId == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "subscription_queue_unavailable",
                    "Subscription unavailable", "The subscription could not be accepted because the queue is unavailable.");
        }
        return subscriptionId;
    }
}