package com.tfdsimoes.subscription.loyalty;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;

@Service
public class LoyaltyProfileService {

    static final int MAX_POINTS = 5_000;
    static final int REGISTRATION_AGE_YEARS = 5;

    private final Clock clock;

    public LoyaltyProfileService(Clock clock) {
        this.clock = clock;
    }

    public LoyaltyProfileResponse getProfile(String emailAddress) {
        Instant now = clock.instant();
        Instant earliestRegistration = registrationWindowStart(now);
        long windowSeconds = Duration.between(earliestRegistration, now).getSeconds();
        long ageSeconds = ThreadLocalRandom.current().nextLong(windowSeconds + 1);
        Instant registrationDate = now.minusSeconds(ageSeconds);
        int points = ThreadLocalRandom.current().nextInt(MAX_POINTS + 1);
        return new LoyaltyProfileResponse(emailAddress, points, registrationDate);
    }

    static Instant registrationWindowStart(Instant now) {
        return now.atZone(ZoneOffset.UTC).minusYears(REGISTRATION_AGE_YEARS).toInstant();
    }
}
