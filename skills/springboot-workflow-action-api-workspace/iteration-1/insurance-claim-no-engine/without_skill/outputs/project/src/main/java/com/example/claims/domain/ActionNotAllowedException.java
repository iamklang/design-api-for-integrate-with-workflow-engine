package com.example.claims.domain;

public class ActionNotAllowedException extends RuntimeException {

    private final ClaimAction action;
    private final ClaimStatus currentStatus;

    public ActionNotAllowedException(ClaimAction action, ClaimStatus currentStatus) {
        super("Action " + action + " is not allowed when claim status is " + currentStatus);
        this.action = action;
        this.currentStatus = currentStatus;
    }

    public ClaimAction getAction() { return action; }
    public ClaimStatus getCurrentStatus() { return currentStatus; }
}
