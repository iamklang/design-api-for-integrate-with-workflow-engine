package com.example.debitcard.application;

public class InvalidIdempotencyKeyException extends RuntimeException {
    public InvalidIdempotencyKeyException() {
        super("Idempotency-Key must be a quoted string of 8-128 characters from A-Z a-z 0-9 _ - : .");
    }
}
