package com.example.onboarding.domain;

/** The caller is authenticated but does not hold the role required for the action (HTTP 403). */
public class ActionForbiddenException extends RuntimeException {

    public ActionForbiddenException(String message) {
        super(message);
    }
}
