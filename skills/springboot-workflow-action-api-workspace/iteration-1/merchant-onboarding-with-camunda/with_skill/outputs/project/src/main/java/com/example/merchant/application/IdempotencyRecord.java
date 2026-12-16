package com.example.merchant.application;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "idempotency_record")
public class IdempotencyRecord {

    /** SHA-256 of actor + application id + Idempotency-Key: the key is scoped, not global. */
    @Id
    @Column(length = 64)
    private String scopeKey;

    @Column(nullable = false, length = 64)
    private String requestHash;

    @Lob
    @Column(nullable = false)
    private String responseBody;

    @Column(nullable = false)
    private Instant createdAt;

    protected IdempotencyRecord() {
    }

    public IdempotencyRecord(String scopeKey, String requestHash, String responseBody, Instant createdAt) {
        this.scopeKey = scopeKey;
        this.requestHash = requestHash;
        this.responseBody = responseBody;
        this.createdAt = createdAt;
    }

    public String getRequestHash() { return requestHash; }
    public String getResponseBody() { return responseBody; }
    public Instant getCreatedAt() { return createdAt; }
}
