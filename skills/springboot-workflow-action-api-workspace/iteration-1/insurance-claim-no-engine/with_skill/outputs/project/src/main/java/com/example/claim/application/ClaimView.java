package com.example.claim.application;

import com.example.claim.domain.ClaimStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record ClaimView(
        UUID id,
        ClaimStatus status,
        long version,
        String policyNumber,
        LocalDate incidentDate,
        BigDecimal amount,
        Instant submittedAt,
        List<String> evidenceFileIds,
        String reviewerId,
        Instant reviewStartedAt,
        BigDecimal approvedAmount,
        String rejectionReason,
        String decidedBy,
        Instant decidedAt,
        List<AllowedAction> allowedActions) {
}
