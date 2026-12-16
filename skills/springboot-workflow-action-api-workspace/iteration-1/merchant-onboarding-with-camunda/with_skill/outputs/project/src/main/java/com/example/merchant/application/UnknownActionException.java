package com.example.merchant.application;

import java.util.Set;

public class UnknownActionException extends RuntimeException {
    private final String action;
    private final Set<String> supportedActions;

    public UnknownActionException(String action, Set<String> supportedActions) {
        super("Unknown action '" + action + "'");
        this.action = action;
        this.supportedActions = supportedActions;
    }

    public String action() { return action; }
    public Set<String> supportedActions() { return supportedActions; }
}
