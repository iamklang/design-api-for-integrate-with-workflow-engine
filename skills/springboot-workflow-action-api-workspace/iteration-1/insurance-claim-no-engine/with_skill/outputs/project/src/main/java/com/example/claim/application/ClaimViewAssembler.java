package com.example.claim.application;

import com.example.claim.domain.ActionType;
import com.example.claim.domain.Claim;
import org.springframework.stereotype.Component;

import java.util.List;

/** allowedActions = transitions open in the current status AND permitted for this actor's roles. */
@Component
public class ClaimViewAssembler {

    private final ActionHandlerRegistry registry;

    public ClaimViewAssembler(ActionHandlerRegistry registry) {
        this.registry = registry;
    }

    public ClaimView toView(Claim claim, Actor actor) {
        String href = "/claims/" + claim.getId() + "/actions";
        List<AllowedAction> allowed = claim.availableActions().stream()
                .filter(a -> actor.hasAnyRole(registry.get(a).allowedRoles()))
                .map(ActionType::name)
                .map(name -> new AllowedAction(name, "POST", href))
                .toList();
        return new ClaimView(claim.getId(), claim.getStatus(), claim.getVersion(),
                claim.getPolicyNumber(), claim.getIncidentDate(), claim.getAmount(), claim.getSubmittedAt(),
                claim.getEvidenceFileIds(), claim.getReviewerId(), claim.getReviewStartedAt(),
                claim.getApprovedAmount(), claim.getRejectionReason(), claim.getDecidedBy(), claim.getDecidedAt(),
                allowed);
    }
}
