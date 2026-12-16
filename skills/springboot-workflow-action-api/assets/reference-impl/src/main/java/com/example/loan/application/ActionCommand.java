package com.example.loan.application;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

/** Everything the controller extracted from the HTTP request, already transport-neutral. */
public record ActionCommand(
        UUID applicationId,
        String action,
        JsonNode data,
        VersionPrecondition ifMatch,
        String idempotencyKey,
        String requestHash,
        Actor actor) {
}
