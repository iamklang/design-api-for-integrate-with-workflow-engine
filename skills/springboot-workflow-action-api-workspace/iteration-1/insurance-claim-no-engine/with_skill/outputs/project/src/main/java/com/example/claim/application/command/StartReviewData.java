package com.example.claim.application.command;

/** START_REVIEW carries no fields; "data" must be absent or {} (any field is rejected as unknown). */
public record StartReviewData() implements ActionData {
}
