package com.example.loan.application.command;

/** Closed catalogue of action payloads. A new action needs a new record here and a handler. */
public sealed interface ActionData
        permits PersonalInfoData, IncomeData, DocumentsData, ConfirmData, CancelData {
}
