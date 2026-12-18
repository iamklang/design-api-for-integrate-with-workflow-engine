package com.example.debitcard.application.handler;

import com.example.debitcard.application.ActionContext;
import com.example.debitcard.application.ActionHandler;
import com.example.debitcard.application.command.ConfirmData;
import com.example.debitcard.domain.ActionType;
import com.example.debitcard.domain.DebitCardApplication;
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
