package com.example.debitcard.application;

/** 428 precondition-required. */
public class PreconditionRequiredException extends RuntimeException {
    public PreconditionRequiredException() {
        super("This request must be conditional. Read the application, then send its ETag in If-Match, e.g. If-Match: \"3\".");
    }
}
