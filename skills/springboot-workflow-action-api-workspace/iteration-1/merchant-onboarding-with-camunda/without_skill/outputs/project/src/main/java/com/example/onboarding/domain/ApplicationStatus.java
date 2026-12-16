package com.example.onboarding.domain;

/** Lifecycle of a merchant onboarding application. WITHDRAWN and REJECTED are terminal. */
public enum ApplicationStatus {
    DRAFT,
    SUBMITTED,
    WITHDRAWN,
    REJECTED
}
