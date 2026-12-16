package com.example.merchant.domain;

public class ActionNotAllowedException extends RuntimeException {
    private final ActionType action;
    private final OnboardingStatus currentStatus;

    public ActionNotAllowedException(ActionType action, OnboardingStatus currentStatus) {
        super("Action " + action + " is not allowed when status is " + currentStatus);
        this.action = action;
        this.currentStatus = currentStatus;
    }

    public ActionType action() { return action; }
    public OnboardingStatus currentStatus() { return currentStatus; }
}
