package com.example.debitcard.application;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Spec `DebitCardApplication`, member for member and in the same order. Optional members are left out when
 * empty. No `x-pii` value appears here: the account number and citizen id only in masked form.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApplicationView(String id, String status, Progress progress, String accountNumberMasked,
                              String cardProductCode, Instant expiresAt, Steps steps, Rejection rejection,
                              List<AllowedAction> allowedActions, Instant createdAt, Instant updatedAt) {

    public record Progress(int completedSteps, int totalSteps) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Steps(RiskCheck riskCheck, DocumentStep marketConduct, PdpaConsent pdpaConsent, Dopa dopa,
                        Confirmation confirmation) {
    }

    public record Evidence(String channel, String actor, String requestId) {
    }

    public record RiskCheck(String riskLevel, String ruleSetVersion, Instant checkedAt, Evidence evidence) {
    }

    public record DocumentStep(String documentId, String documentVersion, String documentDigest, Instant acceptedAt,
                               Evidence evidence) {
    }

    public record Purpose(String purposeCode, boolean granted) {
    }

    public record PdpaConsent(String documentId, String documentVersion, String documentDigest, List<Purpose> purposes,
                              Instant acceptedAt, Evidence evidence) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Dopa(String result, String citizenIdMasked, int attemptsRemaining, String referenceId,
                       Instant checkedAt, Evidence evidence) {
    }

    public record Confirmation(Instant confirmedAt, Evidence evidence) {
    }

    public record Rejection(String reasonCode, Instant rejectedAt) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AllowedAction(String action, String method, String href, DocumentRef document, StepUp stepUp) {
    }

    public record DocumentRef(String id, String version, String sha256, String href) {
    }

    public record StepUp(String acrValues, long maxAge) {
    }
}
