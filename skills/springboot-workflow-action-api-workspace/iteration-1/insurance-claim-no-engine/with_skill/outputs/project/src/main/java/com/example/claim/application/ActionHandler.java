package com.example.claim.application;

import com.example.claim.application.command.ActionData;
import com.example.claim.domain.ActionType;
import com.example.claim.domain.Claim;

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

    /** Calls the one aggregate mutator for this action; the aggregate enforces the transition table. */
    void handle(Claim claim, D data, Actor actor);

    default void handleUntyped(Claim claim, ActionData data, Actor actor) {
        handle(claim, dataType().cast(data), actor);
    }
}
