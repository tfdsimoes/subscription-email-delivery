package com.tfdsimoes.subscription.common.redis;

/** Default Redis stream names shared by the services. */
public final class RedisStreamNames {

    public static final String PUBLIC_SUBSCRIPTIONS = "public-subscriptions";
    public static final String WINNER_NOTIFICATIONS = "winner-notifications";

    private RedisStreamNames() {
    }
}
