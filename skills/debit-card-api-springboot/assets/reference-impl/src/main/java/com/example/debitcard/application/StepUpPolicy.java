package com.example.debitcard.application;

import com.example.debitcard.domain.ActionType;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

/**
 * RFC 9470: a sensitive action needs `acr` = the configured value and `auth_time` no older than maxAge.
 * Checked right after the action is known and before the role check (spec check order).
 */
@Component
public class StepUpPolicy {

    private final DebitCardProperties.StepUp config;
    private final Clock clock;

    public StepUpPolicy(DebitCardProperties properties, Clock clock) {
        this.config = properties.stepUp();
        this.clock = clock;
    }

    public void check(ActionType action, Actor actor) {
        if (!action.sensitive()) {
            return;
        }
        Instant now = clock.instant();
        boolean strong = config.acr().equals(actor.acr());
        boolean fresh = actor.authTime() != null
                && !actor.authTime().plus(config.maxAge()).isBefore(now)
                && !actor.authTime().isAfter(now.plusSeconds(60)); // small clock skew allowance
        if (!strong || !fresh) {
            throw new StepUpRequiredException(action.name(), config.acr(), config.maxAge().toSeconds());
        }
    }

    public String acr() {
        return config.acr();
    }

    public long maxAgeSeconds() {
        return config.maxAge().toSeconds();
    }
}
