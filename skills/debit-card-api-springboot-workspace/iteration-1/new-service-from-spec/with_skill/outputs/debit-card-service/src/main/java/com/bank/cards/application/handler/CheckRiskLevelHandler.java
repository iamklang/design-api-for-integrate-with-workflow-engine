package com.bank.cards.application.handler;

import com.bank.cards.application.ActionContext;
import com.bank.cards.application.ActionHandler;
import com.bank.cards.application.DebitCardProperties;
import com.bank.cards.application.ExternalCallGuard;
import com.bank.cards.application.command.CheckRiskLevelData;
import com.bank.cards.application.port.RiskEngine;
import com.bank.cards.application.port.RiskEngine.RiskAssessment;
import com.bank.cards.domain.ActionType;
import com.bank.cards.domain.DebitCardApplication;
import org.springframework.stereotype.Component;

@Component
class CheckRiskLevelHandler implements ActionHandler<CheckRiskLevelData> {

    private final RiskEngine riskEngine;
    private final ExternalCallGuard guard;
    private final DebitCardProperties properties;

    CheckRiskLevelHandler(RiskEngine riskEngine, ExternalCallGuard guard, DebitCardProperties properties) {
        this.riskEngine = riskEngine;
        this.guard = guard;
        this.properties = properties;
    }

    @Override public ActionType action() { return ActionType.CHECK_RISK_LEVEL; }
    @Override public Class<CheckRiskLevelData> dataType() { return CheckRiskLevelData.class; }

    @Override
    public Object callExternal(DebitCardApplication snapshot, CheckRiskLevelData data, ActionContext ctx) {
        return guard.call("Risk engine", properties.external().riskTimeout(),
                () -> riskEngine.assess(snapshot.getCustomerId()));
    }

    @Override
    public void apply(DebitCardApplication app, CheckRiskLevelData data, Object external, ActionContext ctx) {
        RiskAssessment r = (RiskAssessment) external;
        app.recordRiskCheck(r.level(), r.ruleSetVersion(), ctx.now(), ctx.evidence());
    }
}
