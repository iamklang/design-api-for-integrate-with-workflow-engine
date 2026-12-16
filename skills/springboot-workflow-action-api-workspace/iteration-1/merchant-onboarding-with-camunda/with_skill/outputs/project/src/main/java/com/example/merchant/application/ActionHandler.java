package com.example.merchant.application;

import com.example.merchant.application.command.ActionData;
import com.example.merchant.domain.ActionType;
import com.example.merchant.domain.MerchantOnboarding;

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
    Map<String, Object> handle(MerchantOnboarding onboarding, D data, Actor actor);

    default Map<String, Object> handleUntyped(MerchantOnboarding onboarding, ActionData data, Actor actor) {
        return handle(onboarding, dataType().cast(data), actor);
    }
}
