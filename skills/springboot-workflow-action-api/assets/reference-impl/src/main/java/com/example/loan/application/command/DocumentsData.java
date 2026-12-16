package com.example.loan.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record DocumentsData(
        @NotEmpty @Size(max = 20) List<@NotBlank String> documentIds) implements ActionData {
}
