package com.example.claim.application.command;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public record SubmitClaimData(
        @NotBlank @Size(max = 50) String policyNumber,
        @NotNull @Past LocalDate incidentDate,
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal amount) implements ActionData {
}
