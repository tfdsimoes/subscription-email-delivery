package com.tfdsimoes.subscription.loyalty;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/loyalty")
public class LoyaltyProfileController {

    private final LoyaltyProfileService loyaltyProfileService;

    public LoyaltyProfileController(LoyaltyProfileService loyaltyProfileService) {
        this.loyaltyProfileService = loyaltyProfileService;
    }

    @PostMapping("/profile")
    public LoyaltyProfileResponse createProfile(@Valid @RequestBody LoyaltyProfileRequest request) {
        return loyaltyProfileService.createProfile(request.emailAddress());
    }
}
