package com.tfdsimoes.subscription.loyalty;

import java.time.Instant;

public record LoyaltyProfileResponse(String emailAddress, int points, Instant registrationDate) {
}
