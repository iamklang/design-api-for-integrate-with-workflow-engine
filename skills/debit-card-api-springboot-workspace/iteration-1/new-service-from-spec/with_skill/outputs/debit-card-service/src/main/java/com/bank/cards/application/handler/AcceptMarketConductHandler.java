package com.bank.cards.application.handler;

import com.bank.cards.application.ActionContext;
import com.bank.cards.application.ActionHandler;
import com.bank.cards.application.DocumentCatalog;
import com.bank.cards.application.command.AcceptMarketConductData;
import com.bank.cards.domain.ActionType;
import com.bank.cards.domain.DebitCardApplication;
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
