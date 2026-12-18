package com.example.debitcard.application.command;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AcceptMarketConductData(
        @NotNull @Pattern(regexp = "^[A-Z0-9][A-Z0-9-]{1,63}$") String documentId,
        @NotNull @Size(max = 32) String documentVersion,
        @NotNull @Pattern(regexp = "^[0-9a-f]{64}$") String documentDigest,
        @NotNull @AssertTrue Boolean accepted) implements ActionData, DocumentFields {
}
