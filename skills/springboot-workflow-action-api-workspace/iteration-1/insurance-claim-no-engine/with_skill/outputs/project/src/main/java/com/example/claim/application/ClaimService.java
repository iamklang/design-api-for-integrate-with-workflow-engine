package com.example.claim.application;

import com.example.claim.application.command.ActionData;
import com.example.claim.domain.Claim;
import com.example.claim.domain.ClaimActionAccepted;
import com.example.claim.domain.ClaimOpened;
import com.example.claim.domain.ClaimRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * The action pipeline in one place. Order matters:
 * resolve action -> role check -> bind + validate data -> idempotency replay ->
 * load + visibility -> If-Match -> state transition (domain) -> flush (@Version) ->
 * publish event -> remember response.
 */
@Service
public class ClaimService {

    private final ClaimRepository repository;
    private final ActionHandlerRegistry registry;
    private final ActionPayloadReader payloadReader;
    private final IdempotencyStore idempotencyStore;
    private final RequestFingerprint fingerprint;
    private final ClaimViewAssembler assembler;
    private final ApplicationEventPublisher events;

    public ClaimService(ClaimRepository repository, ActionHandlerRegistry registry,
                        ActionPayloadReader payloadReader, IdempotencyStore idempotencyStore,
                        RequestFingerprint fingerprint, ClaimViewAssembler assembler,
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
    public ClaimView open(Actor actor) {
        Claim claim = repository.saveAndFlush(Claim.open(UUID.randomUUID(), actor.id()));
        events.publishEvent(new ClaimOpened(claim.getId(), claim.getClaimantId()));
        return assembler.toView(claim, actor);
    }

    @Transactional(readOnly = true)
    public ClaimView get(UUID id, Actor actor) {
        return assembler.toView(loadVisible(id, actor), actor);
    }

    public record ActionResult(ClaimView view, boolean replayed) {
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

        // 4. mobile retry: same key + same body -> replay the stored response; different body -> 422
        String scopeKey = fingerprint.ofText(cmd.actor().id() + "\n" + cmd.claimId() + "\n" + cmd.idempotencyKey());
        Optional<ClaimView> replay = idempotencyStore.replay(scopeKey, cmd.requestHash());
        if (replay.isPresent()) {
            return new ActionResult(replay.get(), true);
        }

        // 5. load; claimants only see their own claims (404, not 403, to avoid leaking ids)
        Claim claim = loadVisible(cmd.claimId(), cmd.actor());
        // 6. lost-update protection (412), e.g. two adjusters working from the same version
        if (!cmd.ifMatch().matches(claim.getVersion())) {
            throw new PreconditionFailedException(claim.getVersion());
        }
        // 7. the domain enforces the transition table (409) and state-dependent rules (400)
        handler.handleUntyped(claim, data, cmd.actor());
        // 8. flush now so @Version is bumped (and checked: UPDATE ... WHERE version = ?) before we build the ETag
        claim = repository.saveAndFlush(claim);

        // 9. same transaction as the change; a future engine/notification listener consumes it after commit
        events.publishEvent(new ClaimActionAccepted(UUID.randomUUID(), claim.getId(), handler.action(),
                claim.getStatus(), cmd.actor().id()));

        // 10. remember the response for retries, in the same transaction
        ClaimView view = assembler.toView(claim, cmd.actor());
        idempotencyStore.remember(scopeKey, cmd.requestHash(), view);
        return new ActionResult(view, false);
    }

    private Claim loadVisible(UUID id, Actor actor) {
        Claim claim = repository.findById(id).orElseThrow(() -> new ClaimNotFoundException(id));
        if (!actor.hasRole(Roles.ADJUSTER) && !claim.isOwnedBy(actor.id())) {
            throw new ClaimNotFoundException(id);
        }
        return claim;
    }
}
