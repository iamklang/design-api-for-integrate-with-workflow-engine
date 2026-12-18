package com.example.debitcard.application;

/** 401 step-up-required with an RFC 9470 challenge. */
public class StepUpRequiredException extends RuntimeException {
    private final String acrValues;
    private final long maxAgeSeconds;

    public StepUpRequiredException(String action, String acrValues, long maxAgeSeconds) {
        super(action + " needs a multi-factor login from the last " + (maxAgeSeconds / 60)
                + " minutes. Log in again and resend the same request.");
        this.acrValues = acrValues;
        this.maxAgeSeconds = maxAgeSeconds;
    }

    public String acrValues() { return acrValues; }
    public long maxAgeSeconds() { return maxAgeSeconds; }
}
