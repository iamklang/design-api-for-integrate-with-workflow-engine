package com.example.loan.application;

import com.example.loan.application.command.ActionData;
import com.example.loan.domain.ActionAccepted;
import com.example.loan.domain.LoanApplication;
import com.example.loan.domain.LoanApplicationOpened;
import com.example.loan.domain.LoanApplicationRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The Option B pipeline in one place. Order matters:
 * resolve action -> role check -> bind + validate data -> idempotency replay ->
 * load + visibility -> If-Match -> state transition (domain) -> flush (@Version) ->
 * publish event (outbox) -> remember response.
 */
@Service
public class LoanApplicationService {

    private final LoanApplicationRepository repository;
    private final ActionHandlerRegistry registry;
    private final ActionPayloadReader payloadReader;
    private final IdempotencyStore idempotencyStore;
    private final RequestFingerprint fingerprint;
    private final LoanApplicationViewAssembler assembler;
    private final ApplicationEventPublisher events;

    public LoanApplicationService(LoanApplicationRepository repository, ActionHandlerRegistry registry,
                                  ActionPayloadReader payloadReader, IdempotencyStore idempotencyStore,
                                  RequestFingerprint fingerprint, LoanApplicationViewAssembler assembler,
                                  ApplicationEventPublisher events) {
        this.repository = repository;
        this.registry = registry;
        this.payloadReader = payloadReader;
        this.idempotencyStore = idempotencyStore;
        this.fingerprint = fingerprint;
        this.assembler = assembler;
        this.events = events;
    }

    @Transactional
    public LoanApplicationView open(Actor actor) {
        LoanApplication app = repository.saveAndFlush(LoanApplication.open(UUID.randomUUID(), actor.id()));
        events.publishEvent(new LoanApplicationOpened(app.getId(), app.getApplicantId()));
        return assembler.toView(app, actor);
    }

    @Transactional(readOnly = true)
    public LoanApplicationView get(UUID id, Actor actor) {
        return assembler.toView(loadVisible(id, actor), actor);
    }

    public record ActionResult(LoanApplicationView view, boolean replayed) {
    }

    @Transactional
    public ActionResult execute(ActionCommand cmd) {
        // 1. which action? (400 unknown-action)
        ActionHandler<?> handler = registry.resolve(cmd.action());
        // 2. may this kind of caller do this action at all? (403) -- before we reveal validation rules
        if (!cmd.actor().hasAnyRole(handler.allowedRoles())) {
            throw new ActionForbiddenException(cmd.action());
        }
        // 3. bind "data" to the action's own type and validate (400 invalid-payload)
        ActionData data = payloadReader.read(cmd.data(), handler.dataType());

        // 4. same key + same payload -> replay the stored response; different payload -> 422
        String scopeKey = fingerprint.ofText(cmd.actor().id() + "\n" + cmd.applicationId() + "\n" + cmd.idempotencyKey());
        Optional<LoanApplicationView> replay = idempotencyStore.replay(scopeKey, cmd.requestHash());
        if (replay.isPresent()) {
            return new ActionResult(replay.get(), true);
        }

        // 5. load; applicants only see their own applications (404, not 403, to avoid leaking ids)
        LoanApplication app = loadVisible(cmd.applicationId(), cmd.actor());
        // 6. lost-update protection (412)
        if (!cmd.ifMatch().matches(app.getVersion())) {
            throw new PreconditionFailedException(app.getVersion());
        }
        // 7. the domain enforces the transition table (409 action-not-allowed)
        Map<String, Object> workflowVariables = handler.handleUntyped(app, data, cmd.actor());
        // 8. flush now so @Version is bumped (and checked) before we build the ETag
        app = repository.saveAndFlush(app);

        // 9. recorded in the Spring Modulith publication log in this transaction; relayed after commit
        events.publishEvent(new ActionAccepted(UUID.randomUUID(), app.getId(), handler.action(),
                app.getStatus(), workflowVariables));

        LoanApplicationView view = assembler.toView(app, cmd.actor());
        idempotencyStore.remember(scopeKey, cmd.requestHash(), view);
        return new ActionResult(view, false);
    }

    private LoanApplication loadVisible(UUID id, Actor actor) {
        LoanApplication app = repository.findById(id).orElseThrow(() -> new LoanApplicationNotFoundException(id));
        if (!actor.hasRole(Roles.OFFICER) && !app.isOwnedBy(actor.id())) {
            throw new LoanApplicationNotFoundException(id);
        }
        return app;
    }
}
