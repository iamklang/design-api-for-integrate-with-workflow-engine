package com.example.merchant.application.command;

/** Closed catalogue of action payloads. A new action needs a new record here and a handler. */
public sealed interface ActionData
        permits BusinessInfoData, BankAccountData, KycDocumentsData, SubmitData, WithdrawData, RejectData {
}
