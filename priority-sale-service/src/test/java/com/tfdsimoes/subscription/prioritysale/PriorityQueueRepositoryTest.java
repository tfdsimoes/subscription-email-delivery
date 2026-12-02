package com.tfdsimoes.subscription.prioritysale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class PriorityQueueRepositoryTest {

    @Test
    void ranksHigherPointsThenEarlierRegistrationThenSubscriptionIdFirst() {
        var highPoints = entry("z-subscription", 100, "2024-01-02T00:00:00Z");
        var earlyDate = entry("z-subscription", 50, "2024-01-01T00:00:00Z");
        var laterDate = entry("a-subscription", 50, "2024-01-02T00:00:00Z");
        var earlyTieBreak = entry("a-subscription", 50, "2024-01-01T00:00:00Z");
        var lateTieBreak = entry("b-subscription", 50, "2024-01-01T00:00:00Z");

        assertThat(PriorityQueueRepository.rank(highPoints))
                .isLessThan(PriorityQueueRepository.rank(earlyDate));
        assertThat(PriorityQueueRepository.rank(earlyDate))
                .isLessThan(PriorityQueueRepository.rank(laterDate));
        assertThat(PriorityQueueRepository.rank(earlyTieBreak))
                .isLessThan(PriorityQueueRepository.rank(lateTieBreak));
    }

    @Test
    void rejectsNegativePointsBeforeTheyCanCorruptLexicographicRanking() {
        assertThatThrownBy(() -> entry("subscription", -1, "2024-01-01T00:00:00Z"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("points");
    }

    private static PriorityQueueEntry entry(String id, int points, String registrationDate) {
        return new PriorityQueueEntry(id, "person@example.com", points, Instant.parse(registrationDate));
    }
}
