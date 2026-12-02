package com.tfdsimoes.subscription.loyalty;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record LoyaltyProfileRequest(
        @NotBlank @Email String emailAddress
) {
}
