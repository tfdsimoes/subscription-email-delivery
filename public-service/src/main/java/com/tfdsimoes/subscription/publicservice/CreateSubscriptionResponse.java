package com.tfdsimoes.subscription.publicservice;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "CreateSubscriptionResponse")
public record CreateSubscriptionResponse(
        @Schema(description = "Identifier for this accepted subscription")
        String subscriptionId) {
}