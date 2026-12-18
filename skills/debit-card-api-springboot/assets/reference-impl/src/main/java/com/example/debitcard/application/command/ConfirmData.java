package com.example.debitcard.application.command;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

public record ConfirmData(@NotNull @AssertTrue Boolean termsAccepted) implements ActionData {
}
