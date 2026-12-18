package com.example.debitcard.application.handler;

import com.example.debitcard.application.ActionContext;
import com.example.debitcard.application.ActionHandler;
import com.example.debitcard.application.DocumentCatalog;
import com.example.debitcard.application.InvalidPayloadException;
import com.example.debitcard.application.command.AcceptPdpaConsentData;
import com.example.debitcard.application.command.PurposeCode;
import com.example.debitcard.application.command.PurposeData;
import com.example.debitcard.domain.ActionType;
import com.example.debitcard.domain.ConsentPurpose;
import com.example.debitcard.domain.DebitCardApplication;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Set;

@Component
class AcceptPdpaConsentHandler implements ActionHandler<AcceptPdpaConsentData> {

    private final DocumentCatalog documents;

    AcceptPdpaConsentHandler(DocumentCatalog documents) {
        this.documents = documents;
    }

    @Override public ActionType action() { return ActionType.ACCEPT_PDPA_CONSENT; }
    @Override public Class<AcceptPdpaConsentData> dataType() { return AcceptPdpaConsentData.class; }

    @Override
    public void precheck(DebitCardApplication app, AcceptPdpaConsentData data) {
        DocumentChecks.requireCurrent(data, documents.currentPdpa());
        Set<PurposeCode> seen = EnumSet.noneOf(PurposeCode.class);
        for (PurposeData p : data.purposes()) {
            if (!seen.add(p.purposeCode())) {
                throw InvalidPayloadException.at("/data/purposes", "must not list a purpose twice");
            }
        }
        for (PurposeCode required : PurposeCode.values()) {
            if (required.required() && data.purposes().stream()
                    .noneMatch(p -> p.purposeCode() == required && Boolean.TRUE.equals(p.granted()))) {
                throw InvalidPayloadException.at("/data/purposes", "must grant the required purpose " + required);
            }
        }
    }

    @Override
    public void apply(DebitCardApplication app, AcceptPdpaConsentData data, Object external, ActionContext ctx) {
        app.acceptPdpaConsent(DocumentChecks.acceptance(data),
                data.purposes().stream().map(p -> new ConsentPurpose(p.purposeCode().name(), p.granted())).toList(),
                ctx.now(), ctx.evidence());
    }
}
