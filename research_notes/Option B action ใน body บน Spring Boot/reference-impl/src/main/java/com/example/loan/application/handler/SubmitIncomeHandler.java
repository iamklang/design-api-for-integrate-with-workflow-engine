package com.example.loan.application.handler;

import com.example.loan.application.ActionHandler;
import com.example.loan.application.Actor;
import com.example.loan.application.Roles;
import com.example.loan.application.command.IncomeData;
import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
class SubmitIncomeHandler implements ActionHandler<IncomeData> {
    public ActionType action() { return ActionType.SUBMIT_INCOME; }
    public Class<IncomeData> dataType() { return IncomeData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.APPLICANT); }

    public Map<String, Object> handle(LoanApplication app, IncomeData d, Actor actor) {
        app.submitIncome(d.monthlyIncome(), d.employerName());
        return Map.of();
    }
}
