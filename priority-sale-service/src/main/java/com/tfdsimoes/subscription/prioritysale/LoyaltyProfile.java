package com.tfdsimoes.subscription.prioritysale;

import java.time.Instant;

public record LoyaltyProfile(String email, int points, Instant registrationDate) {
}
