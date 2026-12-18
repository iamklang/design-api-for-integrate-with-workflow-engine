package com.example.debitcard.application;

/**
 * A final outcome as it is sent and, under the same Idempotency-Key, replayed byte for byte:
 * 2xx and every 4xx except 409 idempotency-request-in-progress. 503 and 5xx are never stored.
 */
public record StoredResponse(int status, String contentType, String body, String etag, String location) {
}
