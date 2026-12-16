package com.example.merchant.application;

import com.example.merchant.domain.OnboardingStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MerchantOnboardingView(
        UUID id,
        OnboardingStatus status,
        long version,
        String merchantId,
        BusinessInfo businessInfo,
        BankAccount bankAccount,
        List<String> kycDocumentIds,
        Instant submittedAt,
        Rejection rejection,
        List<AllowedAction> allowedActions) {

    public record BusinessInfo(String shopName, String registrationNumber) {
    }

    /** accountNumber is masked: only the last 4 digits leave the API. */
    public record BankAccount(String bankCode, String accountNumberMasked) {
    }

    public record Rejection(String reason, String rejectedBy, Instant rejectedAt) {
    }
}
