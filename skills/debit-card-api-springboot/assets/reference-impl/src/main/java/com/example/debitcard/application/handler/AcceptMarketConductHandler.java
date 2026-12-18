package com.example.debitcard.application.handler;

import com.example.debitcard.application.ActionContext;
import com.example.debitcard.application.ActionHandler;
import com.example.debitcard.application.DocumentCatalog;
import com.example.debitcard.application.command.AcceptMarketConductData;
import com.example.debitcard.domain.ActionType;
import com.example.debitcard.domain.DebitCardApplication;
import org.springframework.stereotype.Component;

@Component
class AcceptMarketConductHandler implements ActionHandler<AcceptMarketConductData> {

    private final DocumentCatalog documents;

    AcceptMarketConductHandler(DocumentCatalog documents) {
        this.documents = documents;
    }

    @Override public ActionType action() { return ActionType.ACCEPT_MARKET_CONDUCT; }
    @Override public Class<AcceptMarketConductData> dataType() { return AcceptMarketConductData.class; }

    @Override
    public void precheck(DebitCardApplication app, AcceptMarketConductData data) {
        DocumentChecks.requireCurrent(data, documents.currentMarketConduct(app.getCardProductCode()));
    }

    @Override
    public void apply(DebitCardApplication app, AcceptMarketConductData data, Object external, ActionContext ctx) {
        app.acceptMarketConduct(DocumentChecks.acceptance(data), ctx.now(), ctx.evidence());
    }
}
