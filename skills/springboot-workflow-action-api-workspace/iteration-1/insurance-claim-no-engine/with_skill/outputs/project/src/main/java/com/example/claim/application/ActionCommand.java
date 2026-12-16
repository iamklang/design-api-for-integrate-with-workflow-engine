package com.example.claim.application;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

/** Everything the controller extracted from the HTTP request, already transport-neutral. */
public record ActionCommand(
        UUID claimId,
        String action,
        JsonNode data,
        VersionPrecondition ifMatch,
        String idempotencyKey,
        String requestHash,
        Actor actor) {
}
