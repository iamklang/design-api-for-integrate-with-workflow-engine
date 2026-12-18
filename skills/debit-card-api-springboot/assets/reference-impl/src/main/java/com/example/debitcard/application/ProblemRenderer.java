package com.example.debitcard.application;

import java.util.Optional;

/**
 * Turns an exception into the exact response the API sends, so a final 4xx can be stored under the
 * Idempotency-Key and replayed byte for byte. Empty for outcomes that must not be stored (503, 409
 * in-progress, unexpected errors). Implemented in the web layer.
 */
public interface ProblemRenderer {
    Optional<StoredResponse> renderFinal(RuntimeException e);
}
