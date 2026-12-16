package com.example.onboarding.domain;

/** Every action accepted by {@code POST /api/onboarding-applications/{id}/actions}, with the role allowed to perform it. */
public enum ActionType {
    BUSINESS_INFO(Role.MERCHANT),
    BANK_ACCOUNT(Role.MERCHANT),
    KYC_DOCUMENTS(Role.MERCHANT),
    SUBMIT(Role.MERCHANT),
    WITHDRAW(Role.MERCHANT),
    REJECT(Role.REVIEWER);

    private final Role requiredRole;

    ActionType(Role requiredRole) {
        this.requiredRole = requiredRole;
    }

    public Role requiredRole() {
        return requiredRole;
    }
}
