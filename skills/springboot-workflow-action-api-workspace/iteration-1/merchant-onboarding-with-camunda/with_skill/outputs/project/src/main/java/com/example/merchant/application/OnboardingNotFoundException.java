package com.example.merchant.application;

import java.util.UUID;

public class OnboardingNotFoundException extends RuntimeException {
    public OnboardingNotFoundException(UUID id) {
        super("Merchant onboarding " + id + " not found");
    }
}
