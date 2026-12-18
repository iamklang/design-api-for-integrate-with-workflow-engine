package com.example.debitcard.application.handler;

import com.example.debitcard.application.ActionContext;
import com.example.debitcard.application.ActionHandler;
import com.example.debitcard.application.DebitCardProperties;
import com.example.debitcard.application.ExternalCallGuard;
import com.example.debitcard.application.command.VerifyDopaData;
import com.example.debitcard.application.port.DopaVerifier;
import com.example.debitcard.application.port.DopaVerifier.DopaCheck;
import com.example.debitcard.application.port.DopaVerifier.DopaOutcome;
import com.example.debitcard.domain.ActionType;
import com.example.debitcard.domain.DebitCardApplication;
import org.springframework.stereotype.Component;

/** Sends the ID card data to DOPA and keeps only result, masked citizen id, reference and time. */
@Component
class VerifyDopaHandler implements ActionHandler<VerifyDopaData> {

    private final DopaVerifier dopa;
    private final ExternalCallGuard guard;
    private final DebitCardProperties properties;

    VerifyDopaHandler(DopaVerifier dopa, ExternalCallGuard guard, DebitCardProperties properties) {
        this.dopa = dopa;
        this.guard = guard;
        this.properties = properties;
    }

    @Override public ActionType action() { return ActionType.VERIFY_DOPA; }
    @Override public Class<VerifyDopaData> dataType() { return VerifyDopaData.class; }

    @Override
    public Object callExternal(DebitCardApplication snapshot, VerifyDopaData d, ActionContext ctx) {
        DopaCheck check = new DopaCheck(d.citizenId(), d.laserCode(), d.firstNameTh(), d.lastNameTh(), d.dateOfBirth());
        return guard.call("DOPA", properties.external().dopaTimeout(), () -> dopa.verify(check));
    }

    @Override
    public void apply(DebitCardApplication app, VerifyDopaData d, Object external, ActionContext ctx) {
        DopaOutcome o = (DopaOutcome) external;
        app.recordDopaCheck(o.result(), maskCitizenId(d.citizenId()), o.referenceId(), ctx.now(), ctx.evidence());
    }

    /** Spec: `x-xxxx-xxxxx-45-8` (only the last three digits shown). */
    static String maskCitizenId(String id) {
        return "x-xxxx-xxxxx-" + id.substring(10, 12) + "-" + id.charAt(12);
    }
}
