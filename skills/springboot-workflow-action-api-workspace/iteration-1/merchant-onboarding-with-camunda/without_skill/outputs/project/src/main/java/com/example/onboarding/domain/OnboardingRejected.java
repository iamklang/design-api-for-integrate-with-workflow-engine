package com.example.onboarding.domain;

import java.time.Instant;
import java.util.UUID;

/** Published in the same transaction as the REJECT state change; delivered to Camunda after commit. */
public record OnboardingRejected(UUID applicationId, String merchantId, String rejectedBy, String reason, Instant rejectedAt) {
}
