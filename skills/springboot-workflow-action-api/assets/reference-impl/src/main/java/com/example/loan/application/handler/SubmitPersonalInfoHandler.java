package com.example.loan.application.handler;

import com.example.loan.application.ActionHandler;
import com.example.loan.application.Actor;
import com.example.loan.application.Roles;
import com.example.loan.application.command.PersonalInfoData;
import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
class SubmitPersonalInfoHandler implements ActionHandler<PersonalInfoData> {
    public ActionType action() { return ActionType.SUBMIT_PERSONAL_INFO; }
    public Class<PersonalInfoData> dataType() { return PersonalInfoData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.APPLICANT); }

    public Map<String, Object> handle(LoanApplication app, PersonalInfoData d, Actor actor) {
        app.submitPersonalInfo(d.fullName(), d.birthDate());
        return Map.of();
    }
}
