package com.example.claim.application.handler;

import com.example.claim.application.ActionHandler;
import com.example.claim.application.Actor;
import com.example.claim.application.Roles;
import com.example.claim.application.command.SubmitClaimData;
import com.example.claim.domain.ActionType;
import com.example.claim.domain.Claim;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Set;

@Component
class SubmitClaimHandler implements ActionHandler<SubmitClaimData> {
    private final Clock clock;

    SubmitClaimHandler(Clock clock) {
        this.clock = clock;
    }

    public ActionType action() { return ActionType.SUBMIT_CLAIM; }
    public Class<SubmitClaimData> dataType() { return SubmitClaimData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.CLAIMANT); }

    public void handle(Claim claim, SubmitClaimData d, Actor actor) {
        claim.submit(d.policyNumber(), d.incidentDate(), d.amount(), clock.instant());
    }
}
