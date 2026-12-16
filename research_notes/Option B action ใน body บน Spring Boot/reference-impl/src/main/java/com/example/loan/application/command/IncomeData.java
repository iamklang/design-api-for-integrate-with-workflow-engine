package com.example.loan.application.command;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record IncomeData(
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal monthlyIncome,
        @NotBlank @Size(max = 200) String employerName) implements ActionData {
}
