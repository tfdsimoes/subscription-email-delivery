package com.tfdsimoes.subscription.publicservice;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

@Schema(name = "CreateSubscriptionRequest", description = "Email address to subscribe")
public record CreateSubscriptionRequest(
        @Schema(example = "reader@example.com")
        @NotBlank
        @Email
        String email) {
}