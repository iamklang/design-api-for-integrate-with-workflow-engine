package com.example.loan.domain;

import java.util.EnumSet;
import java.util.Set;

import static com.example.loan.domain.LoanStatus.*;

/**
 * The single transition table. Both enforcement (LoanApplication.transition)
 * and the allowedActions list in responses are derived from it.
 */
public enum ActionType {
    SUBMIT_PERSONAL_INFO(EnumSet.of(DRAFT, PERSONAL_INFO_SUBMITTED), PERSONAL_INFO_SUBMITTED, false),
    SUBMIT_INCOME(EnumSet.of(PERSONAL_INFO_SUBMITTED, INCOME_SUBMITTED), INCOME_SUBMITTED, false),
    SUBMIT_DOCUMENTS(EnumSet.of(INCOME_SUBMITTED, DOCUMENTS_SUBMITTED), DOCUMENTS_SUBMITTED, false),
    CONFIRM(EnumSet.of(DOCUMENTS_SUBMITTED), CONFIRMED, true),
    CANCEL(EnumSet.of(DRAFT, PERSONAL_INFO_SUBMITTED, INCOME_SUBMITTED, DOCUMENTS_SUBMITTED), CANCELLED, true);

    private final Set<LoanStatus> from;
    private final LoanStatus target;
    private final boolean notifiesWorkflow;

    ActionType(Set<LoanStatus> from, LoanStatus target, boolean notifiesWorkflow) {
        this.from = from;
        this.target = target;
        this.notifiesWorkflow = notifiesWorkflow;
    }

    public boolean isAllowedFrom(LoanStatus status) {
        return from.contains(status);
    }

    public LoanStatus target() {
        return target;
    }

    /** Only milestones go to Camunda; step drafts stay in the API's own database. */
    public boolean notifiesWorkflow() {
        return notifiesWorkflow;
    }
}
