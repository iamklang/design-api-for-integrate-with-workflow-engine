package com.example.onboarding.api;

import com.example.onboarding.domain.ActionType;
import com.example.onboarding.domain.ApplicationStatus;
import com.example.onboarding.domain.OnboardingApplication;
import com.example.onboarding.domain.OnboardingStep;
import com.example.onboarding.domain.Role;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Read model returned by every endpoint. Bank account number is masked. */
public record ApplicationResponse(
        UUID id,
        long version,
        String merchantId,
        ApplicationStatus status,
        Set<OnboardingStep> completedSteps,
        Set<ActionType> allowedActions,
        BusinessInfo businessInfo,
        BankAccount bankAccount,
        List<String> kycDocumentIds,
        Instant createdAt,
        Instant updatedAt,
        Instant submittedAt,
        Instant withdrawnAt,
        Rejection rejection
) {

    public record BusinessInfo(String businessName, String registrationNumber) {
    }

    public record BankAccount(String bankCode, String maskedAccountNumber) {
    }

    public record Rejection(String rejectedBy, String reason, Instant rejectedAt) {
    }

    public static ApplicationResponse from(OnboardingApplication app, Role viewerRole) {
        return new ApplicationResponse(
                app.getId(),
                app.getVersion(),
                app.getMerchantId(),
                app.getStatus(),
                app.completedSteps(),
                app.allowedActions(viewerRole),
                app.getBusinessName() == null ? null
                        : new BusinessInfo(app.getBusinessName(), app.getRegistrationNumber()),
                app.getBankCode() == null ? null
                        : new BankAccount(app.getBankCode(), mask(app.getAccountNumber())),
                app.getKycDocumentIds(),
                app.getCreatedAt(),
                app.getUpdatedAt(),
                app.getSubmittedAt(),
                app.getWithdrawnAt(),
                app.getRejectedAt() == null ? null
                        : new Rejection(app.getRejectedBy(), app.getRejectReason(), app.getRejectedAt()));
    }

    static String mask(String accountNumber) {
        if (accountNumber == null || accountNumber.length() <= 4) {
            return accountNumber;
        }
        return "*".repeat(accountNumber.length() - 4) + accountNumber.substring(accountNumber.length() - 4);
    }
}
