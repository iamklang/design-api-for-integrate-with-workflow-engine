package com.example.claims.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * The state machine lives here, in one place: which role may run which action,
 * from which states, and which state the claim ends up in.
 * Without a workflow engine this table is the single source of truth for both
 * the transition guard and the "availableActions" list the client sees.
 */
public enum ClaimAction {

    SUBMIT_CLAIM(Role.CLAIMANT, EnumSet.of(ClaimStatus.DRAFT), ClaimStatus.SUBMITTED),
    ADD_EVIDENCE(Role.CLAIMANT, EnumSet.of(ClaimStatus.DRAFT, ClaimStatus.SUBMITTED), null),
    START_REVIEW(Role.ADJUSTER, EnumSet.of(ClaimStatus.SUBMITTED), ClaimStatus.UNDER_REVIEW),
    APPROVE(Role.ADJUSTER, EnumSet.of(ClaimStatus.UNDER_REVIEW), ClaimStatus.APPROVED),
    REJECT(Role.ADJUSTER, EnumSet.of(ClaimStatus.UNDER_REVIEW), ClaimStatus.REJECTED);

    private final Role role;
    private final Set<ClaimStatus> allowedFrom;
    /** null means the action does not change the status. */
    private final ClaimStatus target;

    ClaimAction(Role role, Set<ClaimStatus> allowedFrom, ClaimStatus target) {
        this.role = role;
        this.allowedFrom = allowedFrom;
        this.target = target;
    }

    public Role role() {
        return role;
    }

    public boolean isAllowedFrom(ClaimStatus status) {
        return allowedFrom.contains(status);
    }

    public ClaimStatus targetFrom(ClaimStatus current) {
        return target == null ? current : target;
    }

    /** Actions the given role can run on a claim in the given status. */
    public static Set<ClaimAction> availableFor(ClaimStatus status, Role role) {
        Set<ClaimAction> result = EnumSet.noneOf(ClaimAction.class);
        for (ClaimAction action : values()) {
            if (action.role == role && action.isAllowedFrom(status)) {
                result.add(action);
            }
        }
        return result;
    }
}
