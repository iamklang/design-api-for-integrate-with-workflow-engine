package com.example.debitcard.application.command;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * All five fields are personal data (`x-pii`, `writeOnly`): sent to DOPA and dropped.
 * toString() is overridden so the values can never reach a log line by accident.
 */
public record VerifyDopaData(
        @NotNull @Pattern(regexp = "^[0-9]{13}$") @ThaiCitizenId String citizenId,
        @NotNull @Pattern(regexp = "^[A-Z]{2}[0-9]{10}$") String laserCode,
        @NotNull @Size(min = 1, max = 100) String firstNameTh,
        @NotNull @Size(min = 1, max = 100) String lastNameTh,
        @NotNull @Past LocalDate dateOfBirth) implements ActionData {

    @Override
    public String toString() {
        return "VerifyDopaData[redacted]";
    }
}
