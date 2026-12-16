package com.example.loan.application.handler;

import com.example.loan.application.ActionHandler;
import com.example.loan.application.Actor;
import com.example.loan.application.Roles;
import com.example.loan.application.command.DocumentsData;
import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
class SubmitDocumentsHandler implements ActionHandler<DocumentsData> {
    public ActionType action() { return ActionType.SUBMIT_DOCUMENTS; }
    public Class<DocumentsData> dataType() { return DocumentsData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.APPLICANT); }

    public Map<String, Object> handle(LoanApplication app, DocumentsData d, Actor actor) {
        app.submitDocuments(d.documentIds());
        return Map.of();
    }
}
