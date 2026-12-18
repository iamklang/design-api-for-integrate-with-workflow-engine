package com.example.debitcard.domain;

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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.example.debitcard.domain.ApplicationStatus.*;

/**
 * The aggregate. Every mutator checks the transition table first, so the rules hold no matter who calls.
 * It stores no personal data beyond the masked account number and masked citizen id (spec "Personal data
 * handling": use, then drop). Each step result keeps its own time and {@link Evidence}.
 */
@Entity
@Table(name = "debit_card_application")
public class DebitCardApplication {

    public static final int TOTAL_STEPS = 5;
    public static final int DOPA_MAX_ATTEMPTS = 3;

    @Id
    private UUID id;
    @Version
    private long version;
    @Column(nullable = false, length = 64)
    private String customerId;
    @Column(nullable = false, length = 16)
    private String accountNumberMasked;
    @Column(nullable = false, length = 32)
    private String cardProductCode;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ApplicationStatus status;
    private int completedSteps;
    @Column(nullable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;
    /** Fixed at creation; does not move when a step completes. Null once final. */
    private Instant expiresAt;

    // steps.riskCheck
    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", length = 16)
    private RiskLevel riskLevel;
    @Column(name = "risk_rule_set_version", length = 64)
    private String riskRuleSetVersion;
    @Column(name = "risk_checked_at")
    private Instant riskCheckedAt;
    @Column(name = "risk_channel", length = 32)
    private String riskChannel;
    @Column(name = "risk_actor", length = 64)
    private String riskActor;
    @Column(name = "risk_request_id", length = 128)
    private String riskRequestId;

    // steps.marketConduct
    @Column(name = "mc_document_id", length = 64)
    private String mcDocumentId;
    @Column(name = "mc_document_version", length = 32)
    private String mcDocumentVersion;
    @Column(name = "mc_document_digest", length = 64)
    private String mcDocumentDigest;
    @Column(name = "mc_accepted_at")
    private Instant mcAcceptedAt;
    @Column(name = "mc_channel", length = 32)
    private String mcChannel;
    @Column(name = "mc_actor", length = 64)
    private String mcActor;
    @Column(name = "mc_request_id", length = 128)
    private String mcRequestId;

    // steps.pdpaConsent
    @Column(name = "pdpa_document_id", length = 64)
    private String pdpaDocumentId;
    @Column(name = "pdpa_document_version", length = 32)
    private String pdpaDocumentVersion;
    @Column(name = "pdpa_document_digest", length = 64)
    private String pdpaDocumentDigest;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "pdpa_consent_purpose", joinColumns = @JoinColumn(name = "application_id"))
    @OrderColumn(name = "position")
    private List<ConsentPurpose> pdpaPurposes = new ArrayList<>();
    @Column(name = "pdpa_accepted_at")
    private Instant pdpaAcceptedAt;
    @Column(name = "pdpa_channel", length = 32)
    private String pdpaChannel;
    @Column(name = "pdpa_actor", length = 64)
    private String pdpaActor;
    @Column(name = "pdpa_request_id", length = 128)
    private String pdpaRequestId;

    // steps.dopa
    @Enumerated(EnumType.STRING)
    @Column(name = "dopa_result", length = 16)
    private DopaResult dopaResult;
    @Column(name = "dopa_citizen_id_masked", length = 20)
    private String dopaCitizenIdMasked;
    @Column(name = "dopa_attempts_remaining")
    private int dopaAttemptsRemaining = DOPA_MAX_ATTEMPTS;
    @Column(name = "dopa_reference_id", length = 64)
    private String dopaReferenceId;
    @Column(name = "dopa_checked_at")
    private Instant dopaCheckedAt;
    @Column(name = "dopa_channel", length = 32)
    private String dopaChannel;
    @Column(name = "dopa_actor", length = 64)
    private String dopaActor;
    @Column(name = "dopa_request_id", length = 128)
    private String dopaRequestId;

    // steps.confirmation
    @Column(name = "confirmed_at")
    private Instant confirmedAt;
    @Column(name = "confirm_channel", length = 32)
    private String confirmChannel;
    @Column(name = "confirm_actor", length = 64)
    private String confirmActor;
    @Column(name = "confirm_request_id", length = 128)
    private String confirmRequestId;

    // rejection / cancellation
    @Enumerated(EnumType.STRING)
    @Column(name = "rejection_reason", length = 40)
    private RejectionReason rejectionReason;
    @Column(name = "rejected_at")
    private Instant rejectedAt;
    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    protected DebitCardApplication() {
    }

    public static DebitCardApplication open(UUID id, String customerId, String accountNumber, String cardProductCode,
                                            Instant now, Duration timeToLive) {
        DebitCardApplication a = new DebitCardApplication();
        a.id = id;
        a.customerId = customerId;
        a.accountNumberMasked = maskAccountNumber(accountNumber);
        a.cardProductCode = cardProductCode;
        a.status = DRAFT;
        a.createdAt = now;
        a.updatedAt = now;
        a.expiresAt = now.plus(timeToLive);
        return a;
    }

    /** Spec: account number as `******7890`. The full number is never stored. */
    static String maskAccountNumber(String accountNumber) {
        return "******" + accountNumber.substring(accountNumber.length() - 4);
    }

    public void recordRiskCheck(RiskLevel level, String ruleSetVersion, Instant now, Evidence ev) {
        ActionType.CHECK_RISK_LEVEL.assertAllowedFrom(status);
        riskLevel = level;
        riskRuleSetVersion = ruleSetVersion;
        riskCheckedAt = now;
        riskChannel = ev.channel();
        riskActor = ev.actor();
        riskRequestId = ev.requestId();
        completedSteps = 1;
        if (level == RiskLevel.HIGH) {
            reject(RejectionReason.HIGH_RISK, now);
        } else {
            moveTo(RISK_CHECKED, now);
        }
    }

    public void acceptMarketConduct(DocumentAcceptance doc, Instant now, Evidence ev) {
        ActionType.ACCEPT_MARKET_CONDUCT.assertAllowedFrom(status);
        mcDocumentId = doc.documentId();
        mcDocumentVersion = doc.documentVersion();
        mcDocumentDigest = doc.documentDigest();
        mcAcceptedAt = now;
        mcChannel = ev.channel();
        mcActor = ev.actor();
        mcRequestId = ev.requestId();
        completedSteps = 2;
        moveTo(MARKET_CONDUCT_ACCEPTED, now);
    }

    public void acceptPdpaConsent(DocumentAcceptance doc, List<ConsentPurpose> purposes, Instant now, Evidence ev) {
        ActionType.ACCEPT_PDPA_CONSENT.assertAllowedFrom(status);
        pdpaDocumentId = doc.documentId();
        pdpaDocumentVersion = doc.documentVersion();
        pdpaDocumentDigest = doc.documentDigest();
        pdpaPurposes.clear();
        pdpaPurposes.addAll(purposes);
        pdpaAcceptedAt = now;
        pdpaChannel = ev.channel();
        pdpaActor = ev.actor();
        pdpaRequestId = ev.requestId();
        completedSteps = 3;
        moveTo(PDPA_CONSENT_ACCEPTED, now);
    }

    /**
     * A mismatch is a business result (200): the status stays and one attempt is used.
     * The third mismatch rejects the application. A match keeps the remaining attempts as they are.
     */
    public void recordDopaCheck(DopaResult result, String citizenIdMasked, String referenceId, Instant now, Evidence ev) {
        ActionType.VERIFY_DOPA.assertAllowedFrom(status);
        dopaResult = result;
        dopaCitizenIdMasked = citizenIdMasked;
        dopaReferenceId = referenceId;
        dopaCheckedAt = now;
        dopaChannel = ev.channel();
        dopaActor = ev.actor();
        dopaRequestId = ev.requestId();
        if (result == DopaResult.MATCHED) {
            completedSteps = 4;
            moveTo(DOPA_VERIFIED, now);
            return;
        }
        dopaAttemptsRemaining = Math.max(0, dopaAttemptsRemaining - 1);
        if (dopaAttemptsRemaining == 0) {
            reject(RejectionReason.DOPA_ATTEMPTS_EXCEEDED, now);
        } else {
            updatedAt = now;
        }
    }

    public void confirm(Instant now, Evidence ev) {
        ActionType.CONFIRM.assertAllowedFrom(status);
        confirmedAt = now;
        confirmChannel = ev.channel();
        confirmActor = ev.actor();
        confirmRequestId = ev.requestId();
        completedSteps = 5;
        moveTo(CONFIRMED, now);
    }

    public void cancel(String reason, Instant now) {
        ActionType.CANCEL.assertAllowedFrom(status);
        cancelReason = reason;
        moveTo(CANCELLED, now);
    }

    /** Server-side transition at `expiresAt`; no action and no evidence from a customer. */
    public boolean expireIfDue(Instant now) {
        if (status.isFinal() || expiresAt == null || now.isBefore(expiresAt)) {
            return false;
        }
        moveTo(EXPIRED, now);
        return true;
    }

    private void reject(RejectionReason reason, Instant now) {
        rejectionReason = reason;
        rejectedAt = now;
        moveTo(REJECTED, now);
    }

    private void moveTo(ApplicationStatus target, Instant now) {
        status = target;
        updatedAt = now;
        if (target.isFinal()) {
            expiresAt = null;
        }
    }

    public boolean isOwnedBy(String customer) {
        return customerId.equals(customer);
    }

    public UUID getId() { return id; }
    public long getVersion() { return version; }
    public String getCustomerId() { return customerId; }
    public String getAccountNumberMasked() { return accountNumberMasked; }
    public String getCardProductCode() { return cardProductCode; }
    public ApplicationStatus getStatus() { return status; }
    public int getCompletedSteps() { return completedSteps; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public RiskLevel getRiskLevel() { return riskLevel; }
    public String getRiskRuleSetVersion() { return riskRuleSetVersion; }
    public Instant getRiskCheckedAt() { return riskCheckedAt; }
    public Evidence getRiskEvidence() { return new Evidence(riskChannel, riskActor, riskRequestId); }
    public DocumentAcceptance getMarketConductDocument() { return new DocumentAcceptance(mcDocumentId, mcDocumentVersion, mcDocumentDigest); }
    public Instant getMarketConductAcceptedAt() { return mcAcceptedAt; }
    public Evidence getMarketConductEvidence() { return new Evidence(mcChannel, mcActor, mcRequestId); }
    public DocumentAcceptance getPdpaDocument() { return new DocumentAcceptance(pdpaDocumentId, pdpaDocumentVersion, pdpaDocumentDigest); }
    public List<ConsentPurpose> getPdpaPurposes() { return List.copyOf(pdpaPurposes); }
    public Instant getPdpaAcceptedAt() { return pdpaAcceptedAt; }
    public Evidence getPdpaEvidence() { return new Evidence(pdpaChannel, pdpaActor, pdpaRequestId); }
    public DopaResult getDopaResult() { return dopaResult; }
    public String getDopaCitizenIdMasked() { return dopaCitizenIdMasked; }
    public int getDopaAttemptsRemaining() { return dopaAttemptsRemaining; }
    public String getDopaReferenceId() { return dopaReferenceId; }
    public Instant getDopaCheckedAt() { return dopaCheckedAt; }
    public Evidence getDopaEvidence() { return new Evidence(dopaChannel, dopaActor, dopaRequestId); }
    public Instant getConfirmedAt() { return confirmedAt; }
    public Evidence getConfirmationEvidence() { return new Evidence(confirmChannel, confirmActor, confirmRequestId); }
    public RejectionReason getRejectionReason() { return rejectionReason; }
    public Instant getRejectedAt() { return rejectedAt; }
}
