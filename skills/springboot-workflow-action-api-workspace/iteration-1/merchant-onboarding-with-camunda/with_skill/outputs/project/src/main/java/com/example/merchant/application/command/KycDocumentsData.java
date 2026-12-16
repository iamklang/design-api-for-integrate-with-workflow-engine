package com.example.merchant.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record KycDocumentsData(
        @NotEmpty @Size(max = 20) List<@NotBlank @Size(max = 100) String> documentIds) implements ActionData {
}
