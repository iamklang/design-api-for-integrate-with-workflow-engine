package com.example.loan.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "loan_application")
public class LoanApplication {

    @Id
    private UUID id;

    @Version
    private long version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private LoanStatus status;

    @Column(nullable = false, length = 100)
    private String applicantId;

    private String fullName;
    private LocalDate birthDate;
    @Column(precision = 14, scale = 2)
    private BigDecimal monthlyIncome;
    private String employerName;

    @ElementCollection
    @CollectionTable(name = "loan_application_document", joinColumns = @JoinColumn(name = "application_id"))
    @Column(name = "document_id", nullable = false)
    private List<String> documentIds = new ArrayList<>();

    private Instant confirmedAt;
    private String cancelReason;

    protected LoanApplication() {
        // JPA
    }

    public static LoanApplication open(UUID id, String applicantId) {
        LoanApplication app = new LoanApplication();
        app.id = id;
        app.applicantId = applicantId;
        app.status = LoanStatus.DRAFT;
        return app;
    }

    public void submitPersonalInfo(String fullName, LocalDate birthDate) {
        transition(ActionType.SUBMIT_PERSONAL_INFO);
        this.fullName = fullName;
        this.birthDate = birthDate;
    }

    public void submitIncome(BigDecimal monthlyIncome, String employerName) {
        transition(ActionType.SUBMIT_INCOME);
        this.monthlyIncome = monthlyIncome;
        this.employerName = employerName;
    }

    public void submitDocuments(List<String> documentIds) {
        transition(ActionType.SUBMIT_DOCUMENTS);
        this.documentIds.clear();
        this.documentIds.addAll(documentIds);
    }

    public void confirm(Instant now) {
        transition(ActionType.CONFIRM);
        this.confirmedAt = now;
    }

    public void cancel(String reason) {
        transition(ActionType.CANCEL);
        this.cancelReason = reason;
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
        return applicantId.equals(actorId);
    }

    private void transition(ActionType action) {
        if (!action.isAllowedFrom(status)) {
            throw new ActionNotAllowedException(action, status);
        }
        this.status = action.target();
    }

    public UUID getId() { return id; }
    public long getVersion() { return version; }
    public LoanStatus getStatus() { return status; }
    public String getApplicantId() { return applicantId; }
    public String getFullName() { return fullName; }
    public LocalDate getBirthDate() { return birthDate; }
    public BigDecimal getMonthlyIncome() { return monthlyIncome; }
    public String getEmployerName() { return employerName; }
    public List<String> getDocumentIds() { return List.copyOf(documentIds); }
    public Instant getConfirmedAt() { return confirmedAt; }
    public String getCancelReason() { return cancelReason; }
}
