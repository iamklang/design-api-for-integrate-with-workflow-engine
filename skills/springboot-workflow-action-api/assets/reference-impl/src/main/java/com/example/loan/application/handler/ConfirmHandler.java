package com.example.loan.application.handler;

import com.example.loan.application.ActionHandler;
import com.example.loan.application.Actor;
import com.example.loan.application.Roles;
import com.example.loan.application.command.ConfirmData;
import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.Set;

@Component
class ConfirmHandler implements ActionHandler<ConfirmData> {
    private final Clock clock;

    ConfirmHandler(Clock clock) {
        this.clock = clock;
    }

    public ActionType action() { return ActionType.CONFIRM; }
    public Class<ConfirmData> dataType() { return ConfirmData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.APPLICANT); }

    public Map<String, Object> handle(LoanApplication app, ConfirmData d, Actor actor) {
        app.confirm(clock.instant());
        // only what the process needs to route; the full application stays in the API database
        return Map.of("applicationId", app.getId().toString(),
                "monthlyIncome", app.getMonthlyIncome());
    }
}
