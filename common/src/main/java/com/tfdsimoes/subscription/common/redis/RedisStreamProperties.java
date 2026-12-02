package com.tfdsimoes.subscription.common.redis;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configurable names for the Redis streams used for inter-service events. */
@ConfigurationProperties(prefix = "subscription.redis.streams")
public class RedisStreamProperties {

    private String publicSubscriptions = RedisStreamNames.PUBLIC_SUBSCRIPTIONS;
    private String winnerNotifications = RedisStreamNames.WINNER_NOTIFICATIONS;

    public String getPublicSubscriptions() {
        return publicSubscriptions;
    }

    public void setPublicSubscriptions(String publicSubscriptions) {
        this.publicSubscriptions = requireName(publicSubscriptions, "publicSubscriptions");
    }

    public String getWinnerNotifications() {
        return winnerNotifications;
    }

    public void setWinnerNotifications(String winnerNotifications) {
        this.winnerNotifications = requireName(winnerNotifications, "winnerNotifications");
    }

    private static String requireName(String name, String property) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(property + " stream name must not be blank");
        }
        return name;
    }
}
