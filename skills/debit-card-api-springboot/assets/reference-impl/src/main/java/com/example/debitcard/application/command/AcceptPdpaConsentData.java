package com.example.debitcard.application.command;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record AcceptPdpaConsentData(
        @NotNull @Pattern(regexp = "^[A-Z0-9][A-Z0-9-]{1,63}$") String documentId,
        @NotNull @Size(max = 32) String documentVersion,
        @NotNull @Pattern(regexp = "^[0-9a-f]{64}$") String documentDigest,
        @NotEmpty List<@NotNull @Valid PurposeData> purposes) implements ActionData, DocumentFields {
}
