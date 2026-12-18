package com.example.debitcard.domain;

/** 409 action-not-allowed. */
public class ActionNotAllowedException extends RuntimeException {
    private final String action;
    private final ApplicationStatus currentStatus;

    public ActionNotAllowedException(String action, ApplicationStatus currentStatus) {
        super(action + " is not allowed when status is " + currentStatus + ".");
        this.action = action;
        this.currentStatus = currentStatus;
    }

    public String action() { return action; }
    public ApplicationStatus currentStatus() { return currentStatus; }
}
