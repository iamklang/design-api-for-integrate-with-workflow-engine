package com.example.claim.domain;

import java.util.UUID;

/** Published in the same transaction as the new claim. No listener yet: this is the hook for a future engine. */
public record ClaimOpened(UUID claimId, String claimantId) {
}
