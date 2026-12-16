package com.example.claim.domain;

import java.util.EnumSet;
import java.util.Set;

import static com.example.claim.domain.ClaimStatus.*;

/**
 * The single transition table. Both enforcement (Claim.transition) and the allowedActions
 * list in every response are derived from it, so the API never advertises an action the domain rejects.
 * A null target means "stay in the current status" (ADD_EVIDENCE).
 */
public enum ActionType {
    SUBMIT_CLAIM(EnumSet.of(DRAFT, SUBMITTED), SUBMITTED),
    ADD_EVIDENCE(EnumSet.of(DRAFT, SUBMITTED), null),
    START_REVIEW(EnumSet.of(SUBMITTED), UNDER_REVIEW),
    APPROVE(EnumSet.of(UNDER_REVIEW), APPROVED),
    REJECT(EnumSet.of(UNDER_REVIEW), REJECTED);

    private final Set<ClaimStatus> from;
    private final ClaimStatus target;

    ActionType(Set<ClaimStatus> from, ClaimStatus target) {
        this.from = from;
        this.target = target;
    }

    public boolean isAllowedFrom(ClaimStatus status) {
        return from.contains(status);
    }

    public ClaimStatus targetFrom(ClaimStatus current) {
        return target == null ? current : target;
    }
}
