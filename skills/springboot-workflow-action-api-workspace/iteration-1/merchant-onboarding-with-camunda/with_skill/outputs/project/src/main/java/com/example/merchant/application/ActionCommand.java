package com.example.merchant.application;

import tools.jackson.databind.JsonNode;

import java.util.UUID;

/** Everything the controller extracted from the HTTP request, already transport-neutral. */
public record ActionCommand(
        UUID onboardingId,
        String action,
        JsonNode data,
        VersionPrecondition ifMatch,
        String idempotencyKey,
        String requestHash,
        Actor actor) {
}
