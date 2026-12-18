package com.example.debitcard.application.command;

import jakarta.validation.constraints.Size;

public record CancelData(@Size(max = 500) String reason) implements ActionData {
}
