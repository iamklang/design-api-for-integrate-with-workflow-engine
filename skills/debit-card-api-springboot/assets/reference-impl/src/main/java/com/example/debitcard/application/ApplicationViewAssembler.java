package com.example.debitcard.application;

import com.example.debitcard.application.ApplicationView.*;
import com.example.debitcard.domain.ActionType;
import com.example.debitcard.domain.DebitCardApplication;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Builds the response from the aggregate. `allowedActions` comes from the same transition table the domain
 * enforces, filtered by the caller's roles, with the document to show and the step-up hint.
 */
@Component
public class ApplicationViewAssembler {

    private final ActionHandlerRegistry registry;
    private final DocumentCatalog documents;
    private final StepUpPolicy stepUp;
    private final ApiPaths paths;

    public ApplicationViewAssembler(ActionHandlerRegistry registry, DocumentCatalog documents, StepUpPolicy stepUp,
                                    ApiPaths paths) {
        this.registry = registry;
        this.documents = documents;
        this.stepUp = stepUp;
        this.paths = paths;
    }

    public ApplicationView toView(DebitCardApplication a, Actor actor) {
        return new ApplicationView(
                a.getId().toString(),
                a.getStatus().name(),
                new Progress(a.getCompletedSteps(), DebitCardApplication.TOTAL_STEPS),
                a.getAccountNumberMasked(),
                a.getCardProductCode(),
                a.getStatus().isFinal() ? null : a.getExpiresAt(),
                steps(a),
                a.getRejectionReason() == null ? null : new Rejection(a.getRejectionReason().name(), a.getRejectedAt()),
                allowedActions(a, actor),
                a.getCreatedAt(),
                a.getUpdatedAt());
    }

    public List<String> allowedActionNames(DebitCardApplication a, Actor actor) {
        return allowedTypes(a, actor).stream().map(Enum::name).toList();
    }

    private List<ActionType> allowedTypes(DebitCardApplication a, Actor actor) {
        return ActionType.allowedIn(a.getStatus()).stream()
                .filter(t -> actor.hasAnyRole(registry.get(t).allowedRoles()))
                .toList();
    }

    private List<AllowedAction> allowedActions(DebitCardApplication a, Actor actor) {
        String href = paths.actions(a.getId());
        return allowedTypes(a, actor).stream().map(t -> new AllowedAction(t.name(), "POST", href,
                        documentFor(t, a), t.sensitive() ? new StepUp(stepUp.acr(), stepUp.maxAgeSeconds()) : null))
                .toList();
    }

    private DocumentRef documentFor(ActionType t, DebitCardApplication a) {
        DocumentCatalog.Document d = switch (t) {
            case ACCEPT_MARKET_CONDUCT -> documents.currentMarketConduct(a.getCardProductCode());
            case ACCEPT_PDPA_CONSENT -> documents.currentPdpa();
            default -> null;
        };
        return d == null ? null : new DocumentRef(d.id(), d.version(), d.sha256(), paths.document(d.id(), d.version()));
    }

    private static Steps steps(DebitCardApplication a) {
        RiskCheck risk = a.getRiskCheckedAt() == null ? null : new RiskCheck(a.getRiskLevel().name(),
                a.getRiskRuleSetVersion(), a.getRiskCheckedAt(), ev(a.getRiskEvidence()));
        DocumentStep mc = a.getMarketConductAcceptedAt() == null ? null : new DocumentStep(
                a.getMarketConductDocument().documentId(), a.getMarketConductDocument().documentVersion(),
                a.getMarketConductDocument().documentDigest(), a.getMarketConductAcceptedAt(), ev(a.getMarketConductEvidence()));
        PdpaConsent pdpa = a.getPdpaAcceptedAt() == null ? null : new PdpaConsent(
                a.getPdpaDocument().documentId(), a.getPdpaDocument().documentVersion(), a.getPdpaDocument().documentDigest(),
                a.getPdpaPurposes().stream().map(p -> new Purpose(p.getPurposeCode(), p.isGranted())).toList(),
                a.getPdpaAcceptedAt(), ev(a.getPdpaEvidence()));
        Dopa dopa = a.getDopaCheckedAt() == null ? null : new Dopa(a.getDopaResult().name(), a.getDopaCitizenIdMasked(),
                a.getDopaAttemptsRemaining(), a.getDopaReferenceId(), a.getDopaCheckedAt(), ev(a.getDopaEvidence()));
        Confirmation conf = a.getConfirmedAt() == null ? null : new Confirmation(a.getConfirmedAt(), ev(a.getConfirmationEvidence()));
        return new Steps(risk, mc, pdpa, dopa, conf);
    }

    private static Evidence ev(com.example.debitcard.domain.Evidence e) {
        return new Evidence(e.channel(), e.actor(), e.requestId());
    }

}
