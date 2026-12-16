package com.example.claim.application.handler;

import com.example.claim.application.ActionHandler;
import com.example.claim.application.Actor;
import com.example.claim.application.Roles;
import com.example.claim.application.command.ApproveData;
import com.example.claim.domain.ActionType;
import com.example.claim.domain.Claim;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Set;

@Component
class ApproveHandler implements ActionHandler<ApproveData> {
    private final Clock clock;

    ApproveHandler(Clock clock) {
        this.clock = clock;
    }

    public ActionType action() { return ActionType.APPROVE; }
    public Class<ApproveData> dataType() { return ApproveData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.ADJUSTER); }

    public void handle(Claim claim, ApproveData d, Actor actor) {
        claim.approve(d.approvedAmount(), actor.id(), clock.instant());
    }
}
