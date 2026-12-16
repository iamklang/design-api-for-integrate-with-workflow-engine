package com.example.merchant.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectData(@NotBlank @Size(max = 1000) String reason) implements ActionData {
}
