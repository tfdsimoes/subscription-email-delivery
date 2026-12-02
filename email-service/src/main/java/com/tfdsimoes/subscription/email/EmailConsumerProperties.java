package com.tfdsimoes.subscription.email;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "email.consumer")
public class EmailConsumerProperties {

    private String group = "email-consumers";
    private String member = "email-service";
    private int maxDeliveryAttempts = 5;
    private Duration pendingIdle = Duration.ofSeconds(60);
    private Duration retryInitialBackoff = Duration.ofSeconds(1);
    private Duration retryMaxBackoff = Duration.ofMinutes(1);
    private Duration processedEventTtl = Duration.ofDays(30);
    private Duration processingLease = Duration.ofMinutes(1);
    private Duration retryStateTtl = Duration.ofDays(30);
    private Duration deadLetterIndexTtl = Duration.ofDays(365);

    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        this.group = requireText(group, "group");
    }

    public String getMember() {
        return member;
    }

    public void setMember(String member) {
        this.member = requireText(member, "member");
    }

    public int getMaxDeliveryAttempts() {
        return maxDeliveryAttempts;
    }

    public void setMaxDeliveryAttempts(int maxDeliveryAttempts) {
        if (maxDeliveryAttempts < 1) {
            throw new IllegalArgumentException("maxDeliveryAttempts must be at least 1");
        }
        this.maxDeliveryAttempts = maxDeliveryAttempts;
    }

    public Duration getPendingIdle() {
        return pendingIdle;
    }

    public void setPendingIdle(Duration pendingIdle) {
        this.pendingIdle = requirePositive(pendingIdle, "pendingIdle");
    }

    public Duration getRetryInitialBackoff() {
        return retryInitialBackoff;
    }

    public void setRetryInitialBackoff(Duration retryInitialBackoff) {
        this.retryInitialBackoff = requirePositiveMillis(retryInitialBackoff, "retryInitialBackoff");
    }

    public Duration getRetryMaxBackoff() {
        return retryMaxBackoff;
    }

    public void setRetryMaxBackoff(Duration retryMaxBackoff) {
        this.retryMaxBackoff = requirePositiveMillis(retryMaxBackoff, "retryMaxBackoff");
    }

    public Duration getProcessedEventTtl() {
        return processedEventTtl;
    }

    public void setProcessedEventTtl(Duration processedEventTtl) {
        this.processedEventTtl = requirePositiveMillis(processedEventTtl, "processedEventTtl");
    }

    public Duration getProcessingLease() {
        return processingLease;
    }

    public void setProcessingLease(Duration processingLease) {
        this.processingLease = requirePositiveMillis(processingLease, "processingLease");
    }

    public Duration getRetryStateTtl() {
        return retryStateTtl;
    }

    public void setRetryStateTtl(Duration retryStateTtl) {
        this.retryStateTtl = requirePositiveMillis(retryStateTtl, "retryStateTtl");
    }

    public Duration getDeadLetterIndexTtl() {
        return deadLetterIndexTtl;
    }

    public void setDeadLetterIndexTtl(Duration deadLetterIndexTtl) {
        this.deadLetterIndexTtl = requirePositiveMillis(deadLetterIndexTtl, "deadLetterIndexTtl");
    }

    private static String requireText(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(property + " must not be blank");
        }
        return value;
    }

    private static Duration requirePositive(Duration value, String property) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be positive");
        }
        return value;
    }

    private static Duration requirePositiveMillis(Duration value, String property) {
        Duration positive = requirePositive(value, property);
        if (positive.toMillis() < 1) {
            throw new IllegalArgumentException(property + " must be at least one millisecond");
        }
        return positive;
    }

    public void validate() {
        if (retryMaxBackoff.compareTo(retryInitialBackoff) < 0) {
            throw new IllegalArgumentException("retryMaxBackoff must be at least retryInitialBackoff");
        }
    }
}
