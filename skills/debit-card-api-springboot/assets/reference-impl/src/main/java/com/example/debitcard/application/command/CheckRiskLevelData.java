package com.example.debitcard.application.command;

/** No input: the risk engine uses the customer profile. Any member gives 400 (strict binding). */
public record CheckRiskLevelData() implements ActionData {
}
