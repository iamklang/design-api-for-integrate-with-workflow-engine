package com.example.loan.domain;

public class ActionNotAllowedException extends RuntimeException {
    private final ActionType action;
    private final LoanStatus currentStatus;

    public ActionNotAllowedException(ActionType action, LoanStatus currentStatus) {
        super("Action " + action + " is not allowed when status is " + currentStatus);
        this.action = action;
        this.currentStatus = currentStatus;
    }

    public ActionType action() { return action; }
    public LoanStatus currentStatus() { return currentStatus; }
}
