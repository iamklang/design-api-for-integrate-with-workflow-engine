package com.example.debitcard.application;

/** 503 dependency-unavailable with Retry-After. Nothing changed; never stored under the key. */
public class DependencyUnavailableException extends RuntimeException {
    private final long retryAfterSeconds;

    public DependencyUnavailableException(String detail, long retryAfterSeconds) {
        super(detail);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long retryAfterSeconds() { return retryAfterSeconds; }
}
