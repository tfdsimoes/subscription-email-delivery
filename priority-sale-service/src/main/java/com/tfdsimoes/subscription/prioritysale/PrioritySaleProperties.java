package com.tfdsimoes.subscription.prioritysale;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "priority-sale")
public class PrioritySaleProperties {

    private String consumerGroup = "priority-sale";
    private String redisKeyPrefix = "priority-sale:";
    private Duration pendingIdleTime = Duration.ofSeconds(5);
    private long pollDelayMs = 1_000;

    public String getConsumerGroup() {
        return consumerGroup;
    }

    public void setConsumerGroup(String consumerGroup) {
        this.consumerGroup = requireText(consumerGroup, "consumerGroup");
    }

    public String getRedisKeyPrefix() {
        return redisKeyPrefix;
    }

    public void setRedisKeyPrefix(String redisKeyPrefix) {
        this.redisKeyPrefix = requireText(redisKeyPrefix, "redisKeyPrefix");
    }

    public Duration getPendingIdleTime() {
        return pendingIdleTime;
    }

    public void setPendingIdleTime(Duration pendingIdleTime) {
        if (pendingIdleTime == null || pendingIdleTime.isNegative() || pendingIdleTime.isZero()) {
            throw new IllegalArgumentException("pendingIdleTime must be positive");
        }
        this.pendingIdleTime = pendingIdleTime;
    }

    public long getPollDelayMs() {
        return pollDelayMs;
    }

    public void setPollDelayMs(long pollDelayMs) {
        if (pollDelayMs < 1) {
            throw new IllegalArgumentException("pollDelayMs must be positive");
        }
        this.pollDelayMs = pollDelayMs;
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
