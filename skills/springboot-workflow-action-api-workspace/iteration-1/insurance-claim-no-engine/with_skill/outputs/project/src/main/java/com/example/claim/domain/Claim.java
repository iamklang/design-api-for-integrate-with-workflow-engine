package com.example.claim.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "claim")
public class Claim {

    @Id
    private UUID id;

    /** ETag = this version; guards against lost updates (two adjusters, claimant vs adjuster). */
    @Version
    private long version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ClaimStatus status;

    @Column(nullable = false, length = 100)
    private String claimantId;

    @Column(length = 50)
    private String policyNumber;
    private LocalDate incidentDate;
    @Column(precision = 14, scale = 2)
    private BigDecimal amount;
    private Instant submittedAt;

    @ElementCollection
    @OrderColumn(name = "position")
    @CollectionTable(name = "claim_evidence", joinColumns = @JoinColumn(name = "claim_id"))
    @Column(name = "file_id", nullable = false, length = 100)
    private List<String> evidenceFileIds = new ArrayList<>();

    @Column(length = 100)
    private String reviewerId;
    private Instant reviewStartedAt;

    @Column(precision = 14, scale = 2)
    private BigDecimal approvedAmount;
    @Column(length = 1000)
    private String rejectionReason;
    @Column(length = 100)
    private String decidedBy;
    private Instant decidedAt;

    protected Claim() {
        // JPA
    }

    public static Claim open(UUID id, String claimantId) {
        Claim claim = new Claim();
        claim.id = id;
        claim.claimantId = claimantId;
        claim.status = ClaimStatus.DRAFT;
        return claim;
    }

    /** Allowed again while SUBMITTED, so the claimant can correct the claim before review starts. */
    public void submit(String policyNumber, LocalDate incidentDate, BigDecimal amount, Instant now) {
        transition(ActionType.SUBMIT_CLAIM);
        this.policyNumber = policyNumber;
        this.incidentDate = incidentDate;
        this.amount = money(amount);
        this.submittedAt = now;
    }

    /** Appends files; a file id already attached is not added twice. Status does not change. */
    public void addEvidence(List<String> fileIds) {
        transition(ActionType.ADD_EVIDENCE);
        for (String fileId : fileIds) {
            if (!evidenceFileIds.contains(fileId)) {
                evidenceFileIds.add(fileId);
            }
        }
    }

    public void startReview(String adjusterId, Instant now) {
        transition(ActionType.START_REVIEW);
        this.reviewerId = adjusterId;
        this.reviewStartedAt = now;
    }

    public void approve(BigDecimal approvedAmount, String adjusterId, Instant now) {
        requireAllowed(ActionType.APPROVE);
        if (approvedAmount.compareTo(amount) > 0) {
            throw new ClaimRuleViolationException("approvedAmount",
                    "must not exceed the claimed amount " + amount.toPlainString());
        }
        transition(ActionType.APPROVE);
        this.approvedAmount = money(approvedAmount);
        this.decidedBy = adjusterId;
        this.decidedAt = now;
    }

    public void reject(String reason, String adjusterId, Instant now) {
        transition(ActionType.REJECT);
        this.rejectionReason = reason;
        this.decidedBy = adjusterId;
        this.decidedAt = now;
    }

    public Set<ActionType> availableActions() {
        Set<ActionType> result = EnumSet.noneOf(ActionType.class);
        for (ActionType a : ActionType.values()) {
            if (a.isAllowedFrom(status)) {
                result.add(a);
            }
        }
        return result;
    }

    public boolean isOwnedBy(String actorId) {
        return claimantId.equals(actorId);
    }

    /** Same scale as the column, so a fresh response and a later GET/replay show the same number. */
    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }

    private void requireAllowed(ActionType action) {
        if (!action.isAllowedFrom(status)) {
            throw new ActionNotAllowedException(action, status);
        }
    }

    private void transition(ActionType action) {
        requireAllowed(action);
        this.status = action.targetFrom(status);
    }

    public UUID getId() { return id; }
    public long getVersion() { return version; }
    public ClaimStatus getStatus() { return status; }
    public String getClaimantId() { return claimantId; }
    public String getPolicyNumber() { return policyNumber; }
    public LocalDate getIncidentDate() { return incidentDate; }
    public BigDecimal getAmount() { return amount; }
    public Instant getSubmittedAt() { return submittedAt; }
    public List<String> getEvidenceFileIds() { return List.copyOf(evidenceFileIds); }
    public String getReviewerId() { return reviewerId; }
    public Instant getReviewStartedAt() { return reviewStartedAt; }
    public BigDecimal getApprovedAmount() { return approvedAmount; }
    public String getRejectionReason() { return rejectionReason; }
    public String getDecidedBy() { return decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
}
