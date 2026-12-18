package com.example.debitcard.application.command;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Body of POST /debit-card-applications. `accountNumber` is personal data: only its masked form is kept. */
public record CreateApplicationData(
        @NotNull @Pattern(regexp = "^[0-9]{10}$") String accountNumber,
        @NotNull @Pattern(regexp = "^(DEBIT_STANDARD|DEBIT_PLATINUM)$") String cardProductCode) {

    @Override
    public String toString() {
        return "CreateApplicationData[cardProductCode=" + cardProductCode + "]";
    }
}
