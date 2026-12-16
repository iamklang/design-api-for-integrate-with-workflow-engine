package com.example.claim.domain;

/**
 * A rule that needs the claim's own state, so Bean Validation on the payload cannot check it
 * (e.g. approvedAmount must not exceed the claimed amount). {@code field} names the payload field.
 */
public class ClaimRuleViolationException extends RuntimeException {
    private final String field;

    public ClaimRuleViolationException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() { return field; }
}
