package com.example.debitcard.application;

/** 412 precondition-failed, with the current ETag when it is known. */
public class PreconditionFailedException extends RuntimeException {
    private final Long currentVersion;

    public PreconditionFailedException(Long currentVersion) {
        super(currentVersion == null
                ? "The application was changed by another request. Read it and retry with the new ETag."
                : "If-Match does not match current version \"" + currentVersion + "\". Read the application and retry with the new ETag.");
        this.currentVersion = currentVersion;
    }

    public Long currentVersion() { return currentVersion; }
}
