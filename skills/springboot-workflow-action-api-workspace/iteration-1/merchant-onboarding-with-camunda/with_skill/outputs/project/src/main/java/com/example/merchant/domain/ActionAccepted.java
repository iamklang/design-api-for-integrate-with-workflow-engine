package com.example.merchant.domain;

import java.util.Map;
import java.util.UUID;

/** Published inside the business transaction; Spring Modulith stores it in the publication log (outbox). */
public record ActionAccepted(UUID eventId, UUID onboardingId, ActionType action,
                             OnboardingStatus newStatus, Map<String, Object> workflowVariables) {
}
