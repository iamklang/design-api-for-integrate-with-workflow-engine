package com.example.loan.domain;

import java.util.Map;
import java.util.UUID;

/** Published inside the business transaction; Spring Modulith stores it in the publication log. */
public record ActionAccepted(UUID eventId, UUID applicationId, ActionType action,
                             LoanStatus newStatus, Map<String, Object> workflowVariables) {
}
