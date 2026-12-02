package com.tfdsimoes.subscription.loyalty;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoyaltyProfileServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T19:21:44Z");

    private final LoyaltyProfileService service =
            new LoyaltyProfileService(Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void createsProfileWithSameEmailAndBoundedGeneratedValues() {
        LoyaltyProfileResponse profile = service.getProfile("reader@example.com");

        assertThat(profile.email()).isEqualTo("reader@example.com");
        assertThat(profile.points()).isBetween(0, LoyaltyProfileService.MAX_POINTS);
        assertThat(profile.registrationDate())
                .isBetween(LoyaltyProfileService.registrationWindowStart(NOW), NOW);
    }

    @Test
    void registrationWindowUsesFiveCalendarYearsInUtc() {
        Instant registrationWindowStart = LoyaltyProfileService.registrationWindowStart(NOW);

        assertThat(registrationWindowStart).isEqualTo(Instant.parse("2021-12-02T19:21:44Z"));
        assertThat(Duration.between(registrationWindowStart, NOW))
                .isGreaterThan(Duration.ofDays(365 * LoyaltyProfileService.REGISTRATION_AGE_YEARS));
    }
}
