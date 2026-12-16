package com.example.merchant.application.command;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** bankCode = 3-digit Thai bank code (e.g. 002, 004, 014); accountNumber = 10-12 digits. */
public record BankAccountData(
        @NotNull @Pattern(regexp = "\\d{3}", message = "must be a 3-digit bank code") String bankCode,
        @NotNull @Pattern(regexp = "\\d{10,12}", message = "must be 10 to 12 digits") String accountNumber)
        implements ActionData {
}
