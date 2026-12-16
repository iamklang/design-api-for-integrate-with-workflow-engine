package com.example.onboarding.domain;

import java.time.Instant;
import java.util.UUID;

/** Published in the same transaction as the SUBMIT state change; delivered to Camunda after commit. */
public record OnboardingSubmitted(UUID applicationId, String merchantId, Instant submittedAt) {
}
