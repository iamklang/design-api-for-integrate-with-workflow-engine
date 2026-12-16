package com.example.loan.application.handler;

import com.example.loan.application.ActionHandler;
import com.example.loan.application.Actor;
import com.example.loan.application.Roles;
import com.example.loan.application.command.CancelData;
import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
class CancelHandler implements ActionHandler<CancelData> {
    public ActionType action() { return ActionType.CANCEL; }
    public Class<CancelData> dataType() { return CancelData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.APPLICANT, Roles.OFFICER); }

    public Map<String, Object> handle(LoanApplication app, CancelData d, Actor actor) {
        app.cancel(d.reason());
        return Map.of("cancelledBy", actor.id());
    }
}
