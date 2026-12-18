package com.example.debitcard.domain;

/** Spec `ApplicationStatus`. Final statuses have no allowed actions and no `expiresAt`. */
public enum ApplicationStatus {
    DRAFT, RISK_CHECKED, MARKET_CONDUCT_ACCEPTED, PDPA_CONSENT_ACCEPTED, DOPA_VERIFIED,
    CONFIRMED, REJECTED, CANCELLED, EXPIRED;

    public boolean isFinal() {
        return this == CONFIRMED || this == REJECTED || this == CANCELLED || this == EXPIRED;
    }
}
