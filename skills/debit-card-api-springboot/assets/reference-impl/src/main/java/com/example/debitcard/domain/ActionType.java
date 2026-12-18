package com.example.debitcard.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static com.example.debitcard.domain.ApplicationStatus.*;

/**
 * The single transition table (spec "Flow"). It is used both to enforce transitions and to build
 * `allowedActions`, so the API never advertises an action the domain then rejects.
 * Declaration order is the order of `allowedActions`: the next step first, CANCEL last.
 */
public enum ActionType {
    CHECK_RISK_LEVEL(Set.of(DRAFT), false),
    ACCEPT_MARKET_CONDUCT(Set.of(RISK_CHECKED), false),
    ACCEPT_PDPA_CONSENT(Set.of(MARKET_CONDUCT_ACCEPTED), false),
    VERIFY_DOPA(Set.of(PDPA_CONSENT_ACCEPTED), true),
    CONFIRM(Set.of(DOPA_VERIFIED), true),
    CANCEL(Set.of(DRAFT, RISK_CHECKED, MARKET_CONDUCT_ACCEPTED, PDPA_CONSENT_ACCEPTED, DOPA_VERIFIED), false);

    private final Set<ApplicationStatus> from;
    private final boolean sensitive;

    ActionType(Set<ApplicationStatus> from, boolean sensitive) {
        this.from = from;
        this.sensitive = sensitive;
    }

    public boolean allowedFrom(ApplicationStatus status) {
        return from.contains(status);
    }

    /** Needs RFC 9470 step-up (spec: VERIFY_DOPA sends ID card data, CONFIRM commits). */
    public boolean sensitive() {
        return sensitive;
    }

    public void assertAllowedFrom(ApplicationStatus status) {
        if (!allowedFrom(status)) {
            throw new ActionNotAllowedException(this.name(), status);
        }
    }

    public static List<ActionType> allowedIn(ApplicationStatus status) {
        return Arrays.stream(values()).filter(a -> a.allowedFrom(status)).toList();
    }
}
