package com.example.onboarding.domain;

/** The action is valid in general but not allowed in the application's current state (HTTP 409). */
public class InvalidStateTransitionException extends RuntimeException {

    private final String code;

    public InvalidStateTransitionException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
