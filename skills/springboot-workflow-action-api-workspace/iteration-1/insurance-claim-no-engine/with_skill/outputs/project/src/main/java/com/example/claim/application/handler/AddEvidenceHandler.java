package com.example.claim.application.handler;

import com.example.claim.application.ActionHandler;
import com.example.claim.application.Actor;
import com.example.claim.application.Roles;
import com.example.claim.application.command.AddEvidenceData;
import com.example.claim.domain.ActionType;
import com.example.claim.domain.Claim;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
class AddEvidenceHandler implements ActionHandler<AddEvidenceData> {
    public ActionType action() { return ActionType.ADD_EVIDENCE; }
    public Class<AddEvidenceData> dataType() { return AddEvidenceData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.CLAIMANT); }

    public void handle(Claim claim, AddEvidenceData d, Actor actor) {
        claim.addEvidence(d.fileIds());
    }
}
