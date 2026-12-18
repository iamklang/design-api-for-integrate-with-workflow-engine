package com.example.debitcard.application;

import com.example.debitcard.application.command.ActionData;
import com.example.debitcard.domain.ActionType;
import com.example.debitcard.domain.DebitCardApplication;

import java.util.Set;

/**
 * One implementation per action; the registry indexes them by {@link #action()}.
 * An action that calls an external system does it in {@link #callExternal}, which runs OUTSIDE any
 * database transaction and under a time budget; {@link #apply} then runs inside the transaction.
 */
public interface ActionHandler<D extends ActionData> {

    ActionType action();

    Class<D> dataType();

    default Set<String> allowedRoles() {
        return Set.of(Roles.CUSTOMER);
    }

    /** Checks that need the application (e.g. the current document version); throws InvalidPayloadException. */
    default void precheck(DebitCardApplication application, D data) {
    }

    /** External call (risk engine, DOPA). Return null when the action has none. */
    default Object callExternal(DebitCardApplication snapshot, D data, ActionContext ctx) {
        return null;
    }

    void apply(DebitCardApplication application, D data, Object externalResult, ActionContext ctx);

    @SuppressWarnings("unchecked")
    default void precheckUntyped(DebitCardApplication application, ActionData data) {
        precheck(application, (D) data);
    }

    @SuppressWarnings("unchecked")
    default Object callExternalUntyped(DebitCardApplication snapshot, ActionData data, ActionContext ctx) {
        return callExternal(snapshot, (D) data, ctx);
    }

    @SuppressWarnings("unchecked")
    default void applyUntyped(DebitCardApplication application, ActionData data, Object externalResult, ActionContext ctx) {
        apply(application, (D) data, externalResult, ctx);
    }
}
