package com.tfdsimoes.subscription.prioritysale;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "priority-sale")
public class PrioritySaleProperties {

    private String consumerGroup = "priority-sale";
    private String redisKeyPrefix = "priority-sale:";
    private Duration pendingIdleTime = Duration.ofSeconds(5);
    private long pollDelayMs = 1_000;
    private int maxProcessingAttempts = 5;
    private int pendingPageSize = 50;
    private int maxPendingPagesPerPoll = 5;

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

    public int getMaxProcessingAttempts() {
        return maxProcessingAttempts;
    }

    public void setMaxProcessingAttempts(int maxProcessingAttempts) {
        if (maxProcessingAttempts < 1) {
            throw new IllegalArgumentException("maxProcessingAttempts must be positive");
        }
        this.maxProcessingAttempts = maxProcessingAttempts;
    }

    public int getPendingPageSize() {
        return pendingPageSize;
    }

    public void setPendingPageSize(int pendingPageSize) {
        if (pendingPageSize < 1) {
            throw new IllegalArgumentException("pendingPageSize must be positive");
        }
        this.pendingPageSize = pendingPageSize;
    }

    public int getMaxPendingPagesPerPoll() {
        return maxPendingPagesPerPoll;
    }

    public void setMaxPendingPagesPerPoll(int maxPendingPagesPerPoll) {
        if (maxPendingPagesPerPoll < 1) {
            throw new IllegalArgumentException("maxPendingPagesPerPoll must be positive");
        }
        this.maxPendingPagesPerPoll = maxPendingPagesPerPoll;
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
