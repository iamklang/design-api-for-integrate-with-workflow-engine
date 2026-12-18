package com.bank.cards.application.handler;

import com.bank.cards.application.ActionContext;
import com.bank.cards.application.ActionHandler;
import com.bank.cards.application.command.ConfirmData;
import com.bank.cards.domain.ActionType;
import com.bank.cards.domain.DebitCardApplication;
import org.springframework.stereotype.Component;

@Component
class ConfirmHandler implements ActionHandler<ConfirmData> {
    @Override public ActionType action() { return ActionType.CONFIRM; }
    @Override public Class<ConfirmData> dataType() { return ConfirmData.class; }

    @Override
    public void apply(DebitCardApplication app, ConfirmData data, Object external, ActionContext ctx) {
        app.confirm(ctx.now(), ctx.evidence());
    }
}
