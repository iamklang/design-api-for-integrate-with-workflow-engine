package com.example.claim.domain;

import java.util.UUID;

/**
 * Published inside the action's transaction. Nothing listens today (no workflow engine yet).
 * When one is added, consume it after commit (Spring Modulith @ApplicationModuleListener = outbox),
 * never by calling the engine inside the transaction.
 */
public record ClaimActionAccepted(UUID eventId, UUID claimId, ActionType action, ClaimStatus newStatus, String actorId) {
}
