package com.example.merchant.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "merchant_onboarding")
public class MerchantOnboarding {

    @Id
    private UUID id;

    @Version
    private long version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private OnboardingStatus status;

    @Column(nullable = false, length = 100)
    private String merchantId;

    // step 1: business info
    @Column(length = 200)
    private String shopName;
    @Column(length = 13)
    private String registrationNumber;

    // step 2: bank account
    @Column(length = 3)
    private String bankCode;
    @Column(length = 12)
    private String accountNumber;

    // step 3: KYC documents
    @ElementCollection
    @CollectionTable(name = "merchant_onboarding_document", joinColumns = @JoinColumn(name = "onboarding_id"))
    @Column(name = "document_id", nullable = false)
    private List<String> kycDocumentIds = new ArrayList<>();

    private Instant submittedAt;
    @Column(length = 500)
    private String withdrawReason;

    private Instant rejectedAt;
    @Column(length = 100)
    private String rejectedBy;
    @Column(length = 1000)
    private String rejectReason;

    protected MerchantOnboarding() {
        // JPA
    }

    public static MerchantOnboarding open(UUID id, String merchantId) {
        MerchantOnboarding o = new MerchantOnboarding();
        o.id = id;
        o.merchantId = merchantId;
        o.status = OnboardingStatus.DRAFT;
        return o;
    }

    public void submitBusinessInfo(String shopName, String registrationNumber) {
        transition(ActionType.SUBMIT_BUSINESS_INFO);
        this.shopName = shopName;
        this.registrationNumber = registrationNumber;
    }

    public void submitBankAccount(String bankCode, String accountNumber) {
        transition(ActionType.SUBMIT_BANK_ACCOUNT);
        this.bankCode = bankCode;
        this.accountNumber = accountNumber;
    }

    public void submitKycDocuments(List<String> documentIds) {
        transition(ActionType.SUBMIT_KYC_DOCUMENTS);
        this.kycDocumentIds.clear();
        this.kycDocumentIds.addAll(documentIds);
    }

    public void submit(Instant now) {
        transition(ActionType.SUBMIT);
        this.submittedAt = now;
    }

    public void withdraw(String reason) {
        transition(ActionType.WITHDRAW);
        this.withdrawReason = reason;
    }

    public void reject(String reviewerId, String reason, Instant now) {
        transition(ActionType.REJECT);
        this.rejectedBy = reviewerId;
        this.rejectReason = reason;
        this.rejectedAt = now;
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
        return merchantId.equals(actorId);
    }

    private void transition(ActionType action) {
        if (!action.isAllowedFrom(status)) {
            throw new ActionNotAllowedException(action, status);
        }
        this.status = action.target();
    }

    public UUID getId() { return id; }
    public long getVersion() { return version; }
    public OnboardingStatus getStatus() { return status; }
    public String getMerchantId() { return merchantId; }
    public String getShopName() { return shopName; }
    public String getRegistrationNumber() { return registrationNumber; }
    public String getBankCode() { return bankCode; }
    public String getAccountNumber() { return accountNumber; }
    public List<String> getKycDocumentIds() { return List.copyOf(kycDocumentIds); }
    public Instant getSubmittedAt() { return submittedAt; }
    public String getWithdrawReason() { return withdrawReason; }
    public Instant getRejectedAt() { return rejectedAt; }
    public String getRejectedBy() { return rejectedBy; }
    public String getRejectReason() { return rejectReason; }
}
