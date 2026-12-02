package com.tfdsimoes.subscription.publicservice;

import com.tfdsimoes.subscription.common.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Validator;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/subscriptions")
public class SubscriptionController {

    private final SubscriptionIntakeService subscriptionIntakeService;
    private final Validator validator;

    public SubscriptionController(SubscriptionIntakeService subscriptionIntakeService, Validator validator) {
        this.subscriptionIntakeService = Objects.requireNonNull(subscriptionIntakeService);
        this.validator = Objects.requireNonNull(validator);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Accept a public email subscription",
            description = "Creates a distinct subscription and accepts it after it has been enqueued.")
    @ApiResponse(responseCode = "202", description = "Subscription accepted")
    @ApiResponse(responseCode = "400", description = "Email is missing or invalid")
    @ApiResponse(responseCode = "503", description = "Subscription queue is unavailable")
    public ResponseEntity<CreateSubscriptionResponse> createSubscription(
            @RequestBody(required = false) CreateSubscriptionRequest request) {
        if (request == null || !validator.validate(request).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "invalid_email", "Invalid subscription request",
                    "A valid, nonblank email address is required.");
        }

        String subscriptionId = subscriptionIntakeService.accept(request.email());
        return ResponseEntity.accepted().body(new CreateSubscriptionResponse(subscriptionId));
    }
}