package com.example.merchant.domain;

import java.util.EnumSet;
import java.util.Set;

import static com.example.merchant.domain.OnboardingStatus.*;

/**
 * The single transition table. Both enforcement (MerchantOnboarding.transition)
 * and the allowedActions list in responses are derived from it.
 * Re-submitting the current step is allowed so the merchant can fix it.
 */
public enum ActionType {
    SUBMIT_BUSINESS_INFO(EnumSet.of(DRAFT, BUSINESS_INFO_SUBMITTED), BUSINESS_INFO_SUBMITTED, false),
    SUBMIT_BANK_ACCOUNT(EnumSet.of(BUSINESS_INFO_SUBMITTED, BANK_ACCOUNT_SUBMITTED), BANK_ACCOUNT_SUBMITTED, false),
    SUBMIT_KYC_DOCUMENTS(EnumSet.of(BANK_ACCOUNT_SUBMITTED, KYC_DOCUMENTS_SUBMITTED), KYC_DOCUMENTS_SUBMITTED, false),
    SUBMIT(EnumSet.of(KYC_DOCUMENTS_SUBMITTED), SUBMITTED, true),
    WITHDRAW(EnumSet.of(DRAFT, BUSINESS_INFO_SUBMITTED, BANK_ACCOUNT_SUBMITTED, KYC_DOCUMENTS_SUBMITTED), WITHDRAWN, false),
    REJECT(EnumSet.of(SUBMITTED), REJECTED, true);

    private final Set<OnboardingStatus> from;
    private final OnboardingStatus target;
    private final boolean notifiesWorkflow;

    ActionType(Set<OnboardingStatus> from, OnboardingStatus target, boolean notifiesWorkflow) {
        this.from = from;
        this.target = target;
        this.notifiesWorkflow = notifiesWorkflow;
    }

    public boolean isAllowedFrom(OnboardingStatus status) {
        return from.contains(status);
    }

    public OnboardingStatus target() {
        return target;
    }

    /**
     * Only milestones go to Camunda (SUBMIT starts the process, REJECT is a message).
     * Step drafts and WITHDRAW (always before SUBMIT, so no process exists yet) stay in the API database.
     */
    public boolean notifiesWorkflow() {
        return notifiesWorkflow;
    }
}
