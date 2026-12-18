package com.example.debitcard.application;

/** 422 idempotency-key-reused (draft §2.7). */
public class IdempotencyKeyReusedException extends RuntimeException {
    public IdempotencyKeyReusedException() {
        super("This Idempotency-Key was already used with a different request. Use a new key for a new request.");
    }
}
