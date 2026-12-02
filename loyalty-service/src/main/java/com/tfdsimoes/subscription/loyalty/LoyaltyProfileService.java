package com.tfdsimoes.subscription.loyalty;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;

@Service
public class LoyaltyProfileService {

    static final int MAX_POINTS = 5_000;
    static final Duration MAX_REGISTRATION_AGE = Duration.ofDays(365 * 5L);

    private final Clock clock;

    public LoyaltyProfileService(Clock clock) {
        this.clock = clock;
    }

    public LoyaltyProfileResponse createProfile(String emailAddress) {
        Instant now = clock.instant();
        long ageSeconds = ThreadLocalRandom.current().nextLong(MAX_REGISTRATION_AGE.toSeconds() + 1);
        Instant registrationDate = now.minusSeconds(ageSeconds);
        int points = ThreadLocalRandom.current().nextInt(MAX_POINTS + 1);
        return new LoyaltyProfileResponse(emailAddress, points, registrationDate);
    }
}
