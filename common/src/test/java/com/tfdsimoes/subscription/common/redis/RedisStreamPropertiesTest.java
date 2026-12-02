package com.tfdsimoes.subscription.common.redis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RedisStreamPropertiesTest {

    @Test
    void suppliesSharedDefaultsAndAllowsNonblankOverrides() {
        var properties = new RedisStreamProperties();

        assertThat(properties.getPublicSubscriptions()).isEqualTo(RedisStreamNames.PUBLIC_SUBSCRIPTIONS);
        assertThat(properties.getWinnerNotifications()).isEqualTo(RedisStreamNames.WINNER_NOTIFICATIONS);

        properties.setPublicSubscriptions("subscriptions-v2");
        assertThat(properties.getPublicSubscriptions()).isEqualTo("subscriptions-v2");
    }

    @Test
    void rejectsBlankStreamNames() {
        assertThatThrownBy(() -> new RedisStreamProperties().setWinnerNotifications(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be blank");
    }
}
