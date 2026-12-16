package com.example.merchant.domain;

public enum OnboardingStatus {
    DRAFT,
    BUSINESS_INFO_SUBMITTED,
    BANK_ACCOUNT_SUBMITTED,
    KYC_DOCUMENTS_SUBMITTED,
    /** Handed to Camunda for review. Only a reviewer can act from here (REJECT). */
    SUBMITTED,
    WITHDRAWN,
    REJECTED;

    public boolean isTerminal() {
        return this == WITHDRAWN || this == REJECTED;
    }
}
