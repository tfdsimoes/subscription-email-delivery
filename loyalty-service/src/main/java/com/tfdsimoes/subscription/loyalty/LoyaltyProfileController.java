package com.tfdsimoes.subscription.loyalty;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LoyaltyProfileController {

    private final LoyaltyProfileService loyaltyProfileService;

    public LoyaltyProfileController(LoyaltyProfileService loyaltyProfileService) {
        this.loyaltyProfileService = loyaltyProfileService;
    }

    @GetMapping("/loyalty")
    public LoyaltyProfileResponse getProfile(
            @RequestParam @NotBlank @Email String emailAddress) {
        return loyaltyProfileService.getProfile(emailAddress);
    }
}
