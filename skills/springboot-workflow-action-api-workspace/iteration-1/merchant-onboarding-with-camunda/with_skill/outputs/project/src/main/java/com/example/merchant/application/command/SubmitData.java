package com.example.merchant.application.command;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

public record SubmitData(@NotNull @AssertTrue Boolean termsAccepted) implements ActionData {
}
