package com.example.debitcard.application.command;

/** Marker for the `data` record of each action. */
public sealed interface ActionData permits CheckRiskLevelData, AcceptMarketConductData, AcceptPdpaConsentData,
        VerifyDopaData, ConfirmData, CancelData {
}
