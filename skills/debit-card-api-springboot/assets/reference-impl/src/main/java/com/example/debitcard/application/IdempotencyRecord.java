package com.example.debitcard.application;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One row per (caller, application or "create", key), stored as the SHA-256 of the three, so the key is scoped.
 * IN_PROGRESS is committed before the work starts, which is how a concurrent duplicate sees 409.
 * Holds the fingerprint and the response only: never the request body, so no personal data.
 */
@Entity
@Table(name = "idempotency_record")
public class IdempotencyRecord {

    public enum State { IN_PROGRESS, COMPLETED }

    @Id
    @Column(length = 64)
    private String scopeKey;
    @Column(nullable = false, length = 64)
    private String requestHash;
    @Column(nullable = false, length = 16)
    private State state;
    private Integer responseStatus;
    @Column(length = 64)
    private String contentType;
    @Lob
    private String responseBody;
    @Column(length = 32)
    private String etag;
    @Column(length = 256)
    private String location;
    @Column(nullable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;

    protected IdempotencyRecord() {
    }

    public IdempotencyRecord(String scopeKey, String requestHash, Instant now) {
        this.scopeKey = scopeKey;
        restart(requestHash, now);
    }

    void restart(String hash, Instant now) {
        requestHash = hash;
        state = State.IN_PROGRESS;
        responseStatus = null;
        contentType = null;
        responseBody = null;
        etag = null;
        location = null;
        createdAt = now;
        updatedAt = now;
    }

    void complete(StoredResponse r, Instant now) {
        state = State.COMPLETED;
        responseStatus = r.status();
        contentType = r.contentType();
        responseBody = r.body();
        etag = r.etag();
        location = r.location();
        updatedAt = now;
    }

    StoredResponse response() {
        return new StoredResponse(responseStatus, contentType, responseBody, etag, location);
    }

    public String getScopeKey() { return scopeKey; }
    public String getRequestHash() { return requestHash; }
    public State getState() { return state; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
