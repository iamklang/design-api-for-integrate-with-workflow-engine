package com.example.merchant.api;

import java.net.URI;

/** Stable, documented problem "type" URIs (RFC 9457 section 3.1.1). Clients switch on these, not on "detail". */
public final class ProblemTypes {
    private static final String BASE = "https://api.example.com/problems/";

    public static final URI UNKNOWN_ACTION = URI.create(BASE + "unknown-action");
    public static final URI INVALID_PAYLOAD = URI.create(BASE + "invalid-payload");
    public static final URI ACTION_NOT_ALLOWED = URI.create(BASE + "action-not-allowed");
    public static final URI FORBIDDEN_ACTION = URI.create(BASE + "forbidden-action");
    public static final URI NOT_FOUND = URI.create(BASE + "not-found");
    public static final URI PRECONDITION_REQUIRED = URI.create(BASE + "precondition-required");
    public static final URI STALE_VERSION = URI.create(BASE + "stale-version");
    public static final URI IDEMPOTENCY_KEY_REUSED = URI.create(BASE + "idempotency-key-reused");
    public static final URI CONCURRENT_REQUEST = URI.create(BASE + "concurrent-request");

    private ProblemTypes() {
    }
}
