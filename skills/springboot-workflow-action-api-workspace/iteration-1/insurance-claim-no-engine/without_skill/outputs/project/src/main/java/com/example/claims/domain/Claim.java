package com.example.claims.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "claim")
public class Claim {

    @Id
    private UUID id;

    /** Optimistic lock. Exposed to clients as the ETag; required back as If-Match. */
    @Version
    private long version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ClaimStatus status;

    @Column(nullable = false)
    private String claimantId;

    private String policyNumber;
    private LocalDate incidentDate;

    @Column(precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(precision = 15, scale = 2)
    private BigDecimal approvedAmount;

    @Column(length = 1000)
    private String rejectReason;

    private String reviewerId;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "claim_evidence", joinColumns = @JoinColumn(name = "claim_id"))
    @OrderColumn(name = "position")
    @Column(name = "file_id", nullable = false)
    private List<String> evidenceFileIds = new ArrayList<>();

    private Instant createdAt;
    private Instant updatedAt;

    protected Claim() {
        // JPA
    }

    public static Claim newDraft(String claimantId, Instant now) {
        Claim claim = new Claim();
        claim.id = UUID.randomUUID();
        claim.status = ClaimStatus.DRAFT;
        claim.claimantId = claimantId;
        claim.createdAt = now;
        claim.updatedAt = now;
        return claim;
    }

    // ---- domain behaviour: each method guards its own transition ----

    public void submit(String policyNumber, LocalDate incidentDate, BigDecimal amount, Instant now) {
        transition(ClaimAction.SUBMIT_CLAIM, now);
        this.policyNumber = policyNumber;
        this.incidentDate = incidentDate;
        this.amount = amount;
    }

    public void addEvidence(Collection<String> fileIds, Instant now) {
        transition(ClaimAction.ADD_EVIDENCE, now);
        for (String fileId : fileIds) {
            if (!evidenceFileIds.contains(fileId)) { // set semantics: re-adding the same file is a no-op
                evidenceFileIds.add(fileId);
            }
        }
    }

    public void startReview(String adjusterId, Instant now) {
        transition(ClaimAction.START_REVIEW, now);
        this.reviewerId = adjusterId;
    }

    public void approve(BigDecimal approvedAmount, String adjusterId, Instant now) {
        if (approvedAmount.compareTo(amount) > 0) {
            throw new BusinessRuleViolationException("APPROVED_AMOUNT_EXCEEDS_CLAIMED",
                    "approvedAmount " + approvedAmount.toPlainString()
                            + " must not exceed claimed amount " + amount.toPlainString());
        }
        transition(ClaimAction.APPROVE, now);
        this.approvedAmount = approvedAmount;
        this.reviewerId = adjusterId;
    }

    public void reject(String reason, String adjusterId, Instant now) {
        transition(ClaimAction.REJECT, now);
        this.rejectReason = reason;
        this.reviewerId = adjusterId;
    }

    private void transition(ClaimAction action, Instant now) {
        if (!action.isAllowedFrom(status)) {
            throw new ActionNotAllowedException(action, status);
        }
        this.status = action.targetFrom(status);
        this.updatedAt = now;
    }

    // ---- getters ----

    public UUID getId() { return id; }
    public long getVersion() { return version; }
    public ClaimStatus getStatus() { return status; }
    public String getClaimantId() { return claimantId; }
    public String getPolicyNumber() { return policyNumber; }
    public LocalDate getIncidentDate() { return incidentDate; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getApprovedAmount() { return approvedAmount; }
    public String getRejectReason() { return rejectReason; }
    public String getReviewerId() { return reviewerId; }
    public List<String> getEvidenceFileIds() { return List.copyOf(evidenceFileIds); }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
