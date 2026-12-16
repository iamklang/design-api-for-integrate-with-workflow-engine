package com.example.loan.application;

import com.example.loan.application.command.ActionData;
import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;

import java.util.Map;
import java.util.Set;

/**
 * One implementation per action. The registry indexes handlers by {@link #action()}.
 *
 * @param <D> the payload type bound from the "data" member of the request
 */
public interface ActionHandler<D extends ActionData> {

    ActionType action();

    Class<D> dataType();

    /** Role-level rule, checked before the payload is bound. */
    Set<String> allowedRoles();

    /** Mutates the aggregate and returns the variables to hand to the workflow (empty if none). */
    Map<String, Object> handle(LoanApplication application, D data, Actor actor);

    default Map<String, Object> handleUntyped(LoanApplication application, ActionData data, Actor actor) {
        return handle(application, dataType().cast(data), actor);
    }
}
