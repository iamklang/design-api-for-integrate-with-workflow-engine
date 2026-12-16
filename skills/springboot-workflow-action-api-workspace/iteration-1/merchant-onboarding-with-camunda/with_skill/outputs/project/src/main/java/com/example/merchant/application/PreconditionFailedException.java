package com.example.merchant.application;

public class PreconditionFailedException extends RuntimeException {
    private final long currentVersion;

    public PreconditionFailedException(long currentVersion) {
        super("If-Match does not match the current version");
        this.currentVersion = currentVersion;
    }

    public long currentVersion() { return currentVersion; }
}
