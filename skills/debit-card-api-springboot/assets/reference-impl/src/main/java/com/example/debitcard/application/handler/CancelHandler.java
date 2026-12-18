package com.example.debitcard.application.handler;

import com.example.debitcard.application.ActionContext;
import com.example.debitcard.application.ActionHandler;
import com.example.debitcard.application.command.CancelData;
import com.example.debitcard.domain.ActionType;
import com.example.debitcard.domain.DebitCardApplication;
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
