package com.example.claim.application.handler;

import com.example.claim.application.ActionHandler;
import com.example.claim.application.Actor;
import com.example.claim.application.Roles;
import com.example.claim.application.command.StartReviewData;
import com.example.claim.domain.ActionType;
import com.example.claim.domain.Claim;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Set;

@Component
class StartReviewHandler implements ActionHandler<StartReviewData> {
    private final Clock clock;

    StartReviewHandler(Clock clock) {
        this.clock = clock;
    }

    public ActionType action() { return ActionType.START_REVIEW; }
    public Class<StartReviewData> dataType() { return StartReviewData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.ADJUSTER); }

    public void handle(Claim claim, StartReviewData d, Actor actor) {
        claim.startReview(actor.id(), clock.instant());
    }
}
