package com.tfdsimoes.subscription.loyalty;

import java.time.Instant;

public record LoyaltyProfileResponse(String email, int points, Instant registrationDate) {
}
