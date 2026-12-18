package com.example.debitcard.application;

/** 409 idempotency-request-in-progress (draft §2.6). Never stored under the key. */
public class RequestInProgressException extends RuntimeException {
    public RequestInProgressException() {
        super("A request with this Idempotency-Key is still being processed. Wait about 1 second and resend it with the same key.");
    }
}
