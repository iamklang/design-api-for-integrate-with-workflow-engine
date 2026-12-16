package com.example.claims.api;

import com.example.claims.domain.Claim;
import com.example.claims.domain.ClaimAction;
import com.example.claims.domain.ClaimStatus;
import com.example.claims.domain.Role;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * availableActions is computed by the server for the current caller, so the client
 * renders buttons from it instead of re-implementing the state machine.
 */
public record ClaimResponse(
        UUID id,
        ClaimStatus status,
        long version,
        String claimantId,
        String policyNumber,
        LocalDate incidentDate,
        BigDecimal amount,
        BigDecimal approvedAmount,
        String rejectReason,
        String reviewerId,
        List<String> evidenceFileIds,
        Set<ClaimAction> availableActions,
        Instant createdAt,
        Instant updatedAt
) {

    public static ClaimResponse of(Claim claim, Role viewerRole) {
        return new ClaimResponse(
                claim.getId(),
                claim.getStatus(),
                claim.getVersion(),
                claim.getClaimantId(),
                claim.getPolicyNumber(),
                claim.getIncidentDate(),
                claim.getAmount(),
                claim.getApprovedAmount(),
                claim.getRejectReason(),
                claim.getReviewerId(),
                claim.getEvidenceFileIds(),
                ClaimAction.availableFor(claim.getStatus(), viewerRole),
                claim.getCreatedAt(),
                claim.getUpdatedAt());
    }

    public String etag() {
        return ETags.of(version);
    }
}
