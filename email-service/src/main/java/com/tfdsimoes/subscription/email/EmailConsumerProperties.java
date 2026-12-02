package com.tfdsimoes.subscription.email;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "email.consumer")
public class EmailConsumerProperties {

    private String group = "email-consumers";
    private String member = "email-service";
    private int maxDeliveryAttempts = 5;
    private Duration pendingIdle = Duration.ofSeconds(60);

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
        if (pendingIdle == null || pendingIdle.isNegative()) {
            throw new IllegalArgumentException("pendingIdle must not be negative");
        }
        this.pendingIdle = pendingIdle;
    }

    private static String requireText(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(property + " must not be blank");
        }
        return value;
    }
}
