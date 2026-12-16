package com.example.claim.application.command;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

/** "not more than the claimed amount" needs the claim, so Claim.approve checks it, not Bean Validation. */
public record ApproveData(
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal approvedAmount) implements ActionData {
}
