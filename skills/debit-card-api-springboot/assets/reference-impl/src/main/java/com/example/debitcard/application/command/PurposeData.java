package com.example.debitcard.application.command;

import jakarta.validation.constraints.NotNull;

public record PurposeData(@NotNull PurposeCode purposeCode, @NotNull Boolean granted) {
}
