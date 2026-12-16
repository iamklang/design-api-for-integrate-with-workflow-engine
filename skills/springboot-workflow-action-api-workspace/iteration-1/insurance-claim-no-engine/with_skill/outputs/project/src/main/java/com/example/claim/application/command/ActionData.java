package com.example.claim.application.command;

/** Closed catalogue of action payloads. A new action needs a new record here and a handler. */
public sealed interface ActionData
        permits SubmitClaimData, AddEvidenceData, StartReviewData, ApproveData, RejectData {
}
