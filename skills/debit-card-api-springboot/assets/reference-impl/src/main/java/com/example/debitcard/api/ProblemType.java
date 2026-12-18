package com.example.debitcard.api;

/** Spec "Problem types" catalog: slug, status and title, exactly as documented. */
enum ProblemType {
    INVALID_PAYLOAD("invalid-payload", 400, "Invalid request data"),
    UNKNOWN_ACTION("unknown-action", 400, "Unknown action"),
    IDEMPOTENCY_KEY_MISSING("idempotency-key-missing", 400, "Idempotency-Key required"),
    INVALID_IDEMPOTENCY_KEY("invalid-idempotency-key", 400, "Invalid Idempotency-Key"),
    UNAUTHORIZED("unauthorized", 401, "Unauthorized"),
    STEP_UP_REQUIRED("step-up-required", 401, "Stronger authentication required"),
    FORBIDDEN_ACTION("forbidden-action", 403, "Action not permitted for your role"),
    NOT_FOUND("not-found", 404, "Application not found"),
    ACTION_NOT_ALLOWED("action-not-allowed", 409, "Action not allowed in current status"),
    IDEMPOTENCY_REQUEST_IN_PROGRESS("idempotency-request-in-progress", 409, "Request still being processed"),
    PRECONDITION_FAILED("precondition-failed", 412, "Application was changed"),
    IDEMPOTENCY_KEY_REUSED("idempotency-key-reused", 422, "Idempotency-Key reused with a different request"),
    PRECONDITION_REQUIRED("precondition-required", 428, "If-Match required"),
    DEPENDENCY_UNAVAILABLE("dependency-unavailable", 503, "Verification service unavailable");

    final String slug;
    final int status;
    final String title;

    ProblemType(String slug, int status, String title) {
        this.slug = slug;
        this.status = status;
        this.title = title;
    }
}
