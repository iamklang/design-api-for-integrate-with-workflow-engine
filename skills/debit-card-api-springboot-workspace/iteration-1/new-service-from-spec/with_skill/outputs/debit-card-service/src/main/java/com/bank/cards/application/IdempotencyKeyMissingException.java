package com.bank.cards.application;

public class IdempotencyKeyMissingException extends RuntimeException {
    public IdempotencyKeyMissingException() {
        super("Send an Idempotency-Key header, e.g. Idempotency-Key: \"<uuid>\". See the type URI for details.");
    }
}
