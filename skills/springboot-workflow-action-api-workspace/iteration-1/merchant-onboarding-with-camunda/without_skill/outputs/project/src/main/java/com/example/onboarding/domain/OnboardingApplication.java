package com.example.onboarding.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Aggregate root of the onboarding workflow. All state rules live here so they are enforced the same way
 * no matter which endpoint or job changes the application.
 *
 * <pre>
 * DRAFT --BUSINESS_INFO / BANK_ACCOUNT / KYC_DOCUMENTS--> DRAFT
 * DRAFT --SUBMIT (all steps done + terms accepted)----> SUBMITTED
 * DRAFT --WITHDRAW-----------------------------------> WITHDRAWN   (terminal)
 * SUBMITTED --REJECT (reviewer, reason)--------------> REJECTED    (terminal)
 * </pre>
 */
@Entity
@Table(name = "onboarding_application")
public class OnboardingApplication {

    @Id
    private UUID id;

    /** Optimistic lock: two concurrent actions on the same application cannot both win. */
    @Version
    private long version;

    @Column(nullable = false, updatable = false, length = 100)
    private String merchantId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ApplicationStatus status;

    @Column(length = 200)
    private String businessName;

    @Column(length = 13)
    private String registrationNumber;

    @Column(length = 10)
    private String bankCode;

    @Column(length = 12)
    private String accountNumber;

    @ElementCollection
    @CollectionTable(name = "onboarding_kyc_document", joinColumns = @JoinColumn(name = "application_id"))
    @OrderColumn(name = "position")
    @Column(name = "document_id", nullable = false, length = 100)
    private List<String> kycDocumentIds = new ArrayList<>();

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    private Instant termsAcceptedAt;
    private Instant submittedAt;
    private Instant withdrawnAt;
    private Instant rejectedAt;

    @Column(length = 100)
    private String rejectedBy;

    @Column(length = 1000)
    private String rejectReason;

    protected OnboardingApplication() {
        // for JPA
    }

    private OnboardingApplication(UUID id, String merchantId, Instant now) {
        this.id = id;
        this.merchantId = merchantId;
        this.status = ApplicationStatus.DRAFT;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public static OnboardingApplication open(String merchantId, Instant now) {
        Objects.requireNonNull(merchantId, "merchantId");
        return new OnboardingApplication(UUID.randomUUID(), merchantId, now);
    }

    // ---------------------------------------------------------------- steps (merchant, DRAFT only)

    public void provideBusinessInfo(String businessName, String registrationNumber, Instant now) {
        requireStatus(ApplicationStatus.DRAFT, ActionType.BUSINESS_INFO);
        this.businessName = businessName;
        this.registrationNumber = registrationNumber;
        touch(now);
    }

    public void provideBankAccount(String bankCode, String accountNumber, Instant now) {
        requireStatus(ApplicationStatus.DRAFT, ActionType.BANK_ACCOUNT);
        requireStepCompleted(OnboardingStep.BUSINESS_INFO, ActionType.BANK_ACCOUNT);
        this.bankCode = bankCode;
        this.accountNumber = accountNumber;
        touch(now);
    }

    public void provideKycDocuments(List<String> documentIds, Instant now) {
        requireStatus(ApplicationStatus.DRAFT, ActionType.KYC_DOCUMENTS);
        requireStepCompleted(OnboardingStep.BANK_ACCOUNT, ActionType.KYC_DOCUMENTS);
        if (documentIds == null || documentIds.isEmpty()) {
            throw new IllegalArgumentException("At least one KYC document is required");
        }
        // de-duplicate while keeping the merchant's order
        this.kycDocumentIds.clear();
        this.kycDocumentIds.addAll(new LinkedHashSet<>(documentIds));
        touch(now);
    }

    // ---------------------------------------------------------------- transitions

    public void submit(boolean termsAccepted, Instant now) {
        requireStatus(ApplicationStatus.DRAFT, ActionType.SUBMIT);
        Set<OnboardingStep> missing = missingSteps();
        if (!missing.isEmpty()) {
            throw new InvalidStateTransitionException("APPLICATION_INCOMPLETE",
                    "Cannot SUBMIT: steps not completed " + missing);
        }
        if (!termsAccepted) {
            throw new InvalidStateTransitionException("TERMS_NOT_ACCEPTED", "Terms and conditions must be accepted");
        }
        this.status = ApplicationStatus.SUBMITTED;
        this.termsAcceptedAt = now;
        this.submittedAt = now;
        touch(now);
    }

    public void withdraw(Instant now) {
        requireStatus(ApplicationStatus.DRAFT, ActionType.WITHDRAW);
        this.status = ApplicationStatus.WITHDRAWN;
        this.withdrawnAt = now;
        touch(now);
    }

    public void reject(String reviewer, String reason, Instant now) {
        requireStatus(ApplicationStatus.SUBMITTED, ActionType.REJECT);
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Reject reason is required");
        }
        this.status = ApplicationStatus.REJECTED;
        this.rejectedBy = reviewer;
        this.rejectReason = reason;
        this.rejectedAt = now;
        touch(now);
    }

    // ---------------------------------------------------------------- queries

    public Set<OnboardingStep> completedSteps() {
        Set<OnboardingStep> done = EnumSet.noneOf(OnboardingStep.class);
        if (businessName != null && registrationNumber != null) {
            done.add(OnboardingStep.BUSINESS_INFO);
        }
        if (bankCode != null && accountNumber != null) {
            done.add(OnboardingStep.BANK_ACCOUNT);
        }
        if (!kycDocumentIds.isEmpty()) {
            done.add(OnboardingStep.KYC_DOCUMENTS);
        }
        return done;
    }

    public Set<OnboardingStep> missingSteps() {
        Set<OnboardingStep> missing = EnumSet.allOf(OnboardingStep.class);
        missing.removeAll(completedSteps());
        return missing;
    }

    /** Actions that would currently succeed for a caller holding {@code role} (used as HATEOAS-style hints for the UI). */
    public Set<ActionType> allowedActions(Role role) {
        Set<ActionType> allowed = EnumSet.noneOf(ActionType.class);
        if (role == Role.MERCHANT && status == ApplicationStatus.DRAFT) {
            Set<OnboardingStep> done = completedSteps();
            allowed.add(ActionType.BUSINESS_INFO);
            if (done.contains(OnboardingStep.BUSINESS_INFO)) {
                allowed.add(ActionType.BANK_ACCOUNT);
            }
            if (done.contains(OnboardingStep.BANK_ACCOUNT)) {
                allowed.add(ActionType.KYC_DOCUMENTS);
            }
            if (done.containsAll(EnumSet.allOf(OnboardingStep.class))) {
                allowed.add(ActionType.SUBMIT);
            }
            allowed.add(ActionType.WITHDRAW);
        }
        if (role == Role.REVIEWER && status == ApplicationStatus.SUBMITTED) {
            allowed.add(ActionType.REJECT);
        }
        return allowed;
    }

    private void requireStatus(ApplicationStatus expected, ActionType action) {
        if (status != expected) {
            throw new InvalidStateTransitionException("INVALID_STATE",
                    "Action " + action + " is not allowed when application is " + status);
        }
    }

    private void requireStepCompleted(OnboardingStep step, ActionType action) {
        if (!completedSteps().contains(step)) {
            throw new InvalidStateTransitionException("STEP_OUT_OF_ORDER",
                    "Action " + action + " requires step " + step + " to be completed first");
        }
    }

    private void touch(Instant now) {
        this.updatedAt = now;
    }

    // ---------------------------------------------------------------- getters

    public UUID getId() {
        return id;
    }

    public long getVersion() {
        return version;
    }

    public String getMerchantId() {
        return merchantId;
    }

    public ApplicationStatus getStatus() {
        return status;
    }

    public String getBusinessName() {
        return businessName;
    }

    public String getRegistrationNumber() {
        return registrationNumber;
    }

    public String getBankCode() {
        return bankCode;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public List<String> getKycDocumentIds() {
        return List.copyOf(kycDocumentIds);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getTermsAcceptedAt() {
        return termsAcceptedAt;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public Instant getWithdrawnAt() {
        return withdrawnAt;
    }

    public Instant getRejectedAt() {
        return rejectedAt;
    }

    public String getRejectedBy() {
        return rejectedBy;
    }

    public String getRejectReason() {
        return rejectReason;
    }
}
