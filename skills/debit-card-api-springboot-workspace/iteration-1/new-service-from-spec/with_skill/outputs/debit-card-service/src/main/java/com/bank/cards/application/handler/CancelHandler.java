package com.bank.cards.application.handler;

import com.bank.cards.application.ActionContext;
import com.bank.cards.application.ActionHandler;
import com.bank.cards.application.command.CancelData;
import com.bank.cards.domain.ActionType;
import com.bank.cards.domain.DebitCardApplication;
import org.springframework.stereotype.Component;

@Component
class CancelHandler implements ActionHandler<CancelData> {
    @Override public ActionType action() { return ActionType.CANCEL; }
    @Override public Class<CancelData> dataType() { return CancelData.class; }

    @Override
    public void apply(DebitCardApplication app, CancelData data, Object external, ActionContext ctx) {
        app.cancel(data.reason(), ctx.now());
    }
}
