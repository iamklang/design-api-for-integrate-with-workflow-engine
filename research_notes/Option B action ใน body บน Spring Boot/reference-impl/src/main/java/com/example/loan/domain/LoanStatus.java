package com.example.loan.domain;

public enum LoanStatus {
    DRAFT,
    PERSONAL_INFO_SUBMITTED,
    INCOME_SUBMITTED,
    DOCUMENTS_SUBMITTED,
    CONFIRMED,
    CANCELLED;

    public boolean isTerminal() {
        return this == CONFIRMED || this == CANCELLED;
    }
}
