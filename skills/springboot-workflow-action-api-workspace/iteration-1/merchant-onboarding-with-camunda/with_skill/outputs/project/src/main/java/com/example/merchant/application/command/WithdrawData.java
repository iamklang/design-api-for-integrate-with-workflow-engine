package com.example.merchant.application.command;

import jakarta.validation.constraints.Size;

public record WithdrawData(@Size(max = 500) String reason) implements ActionData {
}
