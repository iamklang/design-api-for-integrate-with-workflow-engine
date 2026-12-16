package com.example.loan.application;

import java.util.UUID;

public class LoanApplicationNotFoundException extends RuntimeException {
    public LoanApplicationNotFoundException(UUID id) {
        super("Loan application " + id + " not found");
    }
}
