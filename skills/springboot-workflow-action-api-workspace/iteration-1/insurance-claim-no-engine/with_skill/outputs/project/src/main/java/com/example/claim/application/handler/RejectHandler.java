package com.example.claim.application.handler;

import com.example.claim.application.ActionHandler;
import com.example.claim.application.Actor;
import com.example.claim.application.Roles;
import com.example.claim.application.command.RejectData;
import com.example.claim.domain.ActionType;
import com.example.claim.domain.Claim;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Set;

@Component
class RejectHandler implements ActionHandler<RejectData> {
    private final Clock clock;

    RejectHandler(Clock clock) {
        this.clock = clock;
    }

    public ActionType action() { return ActionType.REJECT; }
    public Class<RejectData> dataType() { return RejectData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.ADJUSTER); }

    public void handle(Claim claim, RejectData d, Actor actor) {
        claim.reject(d.reason(), actor.id(), clock.instant());
    }
}
