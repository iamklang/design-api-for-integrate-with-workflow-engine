package com.example.debitcard.application;

/** 404 not-found: unknown id, or another customer's application (never 403, so ids don't leak). */
public class ApplicationNotFoundException extends RuntimeException {
    public ApplicationNotFoundException() {
        super("No application with this id is visible to you.");
    }
}
