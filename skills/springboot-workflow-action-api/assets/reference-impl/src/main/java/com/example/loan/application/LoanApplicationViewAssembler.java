package com.example.loan.application;

import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;
import org.springframework.stereotype.Component;

import java.util.List;

/** allowedActions = transitions open in the current status AND permitted for this actor. */
@Component
public class LoanApplicationViewAssembler {

    private final ActionHandlerRegistry registry;

    public LoanApplicationViewAssembler(ActionHandlerRegistry registry) {
        this.registry = registry;
    }

    public LoanApplicationView toView(LoanApplication app, Actor actor) {
        String href = "/loan-applications/" + app.getId() + "/actions";
        List<AllowedAction> allowed = app.availableActions().stream()
                .filter(a -> actor.hasAnyRole(registry.get(a).allowedRoles()))
                .map(ActionType::name)
                .map(name -> new AllowedAction(name, "POST", href))
                .toList();
        return new LoanApplicationView(app.getId(), app.getStatus(), app.getVersion(),
                app.getFullName(), app.getBirthDate(), app.getMonthlyIncome(), app.getEmployerName(),
                app.getDocumentIds(), app.getConfirmedAt(), allowed);
    }
}
