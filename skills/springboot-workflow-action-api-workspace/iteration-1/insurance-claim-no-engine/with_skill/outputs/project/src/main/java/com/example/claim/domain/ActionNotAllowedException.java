package com.example.claim.domain;

public class ActionNotAllowedException extends RuntimeException {
    private final ActionType action;
    private final ClaimStatus currentStatus;

    public ActionNotAllowedException(ActionType action, ClaimStatus currentStatus) {
        super("Action " + action + " is not allowed when status is " + currentStatus);
        this.action = action;
        this.currentStatus = currentStatus;
    }

    public ActionType action() { return action; }
    public ClaimStatus currentStatus() { return currentStatus; }
}
