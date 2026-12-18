package com.example.debitcard.application;

import com.example.debitcard.domain.ApplicationStatus;

import java.util.List;

/** 409 action-not-allowed with `currentStatus` and the caller's `allowedActions` (spec Problem extension members). */
public class ActionNotAllowedNowException extends RuntimeException {
    private final ApplicationStatus currentStatus;
    private final List<String> allowedActions;

    public ActionNotAllowedNowException(String message, ApplicationStatus currentStatus, List<String> allowedActions) {
        super(message);
        this.currentStatus = currentStatus;
        this.allowedActions = List.copyOf(allowedActions);
    }

    public ApplicationStatus currentStatus() { return currentStatus; }
    public List<String> allowedActions() { return allowedActions; }
}
