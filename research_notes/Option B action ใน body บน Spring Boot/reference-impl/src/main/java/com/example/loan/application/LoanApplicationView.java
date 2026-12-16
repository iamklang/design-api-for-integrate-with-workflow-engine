package com.example.loan.application;

import com.example.loan.domain.LoanStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record LoanApplicationView(
        UUID id,
        LoanStatus status,
        long version,
        String fullName,
        LocalDate birthDate,
        BigDecimal monthlyIncome,
        String employerName,
        List<String> documentIds,
        Instant confirmedAt,
        List<AllowedAction> allowedActions) {
}
