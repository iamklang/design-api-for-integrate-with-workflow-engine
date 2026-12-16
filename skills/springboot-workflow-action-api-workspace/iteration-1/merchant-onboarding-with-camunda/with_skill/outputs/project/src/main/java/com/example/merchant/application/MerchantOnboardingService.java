package com.example.merchant.application;

import com.example.merchant.application.command.ActionData;
import com.example.merchant.domain.ActionAccepted;
import com.example.merchant.domain.MerchantOnboarding;
import com.example.merchant.domain.MerchantOnboardingRepository;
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
public class MerchantOnboardingService {

    private final MerchantOnboardingRepository repository;
    private final ActionHandlerRegistry registry;
    private final ActionPayloadReader payloadReader;
    private final IdempotencyStore idempotencyStore;
    private final RequestFingerprint fingerprint;
    private final MerchantOnboardingViewAssembler assembler;
    private final ApplicationEventPublisher events;

    public MerchantOnboardingService(MerchantOnboardingRepository repository, ActionHandlerRegistry registry,
                                     ActionPayloadReader payloadReader, IdempotencyStore idempotencyStore,
                                     RequestFingerprint fingerprint, MerchantOnboardingViewAssembler assembler,
                                     ApplicationEventPublisher events) {
        this.repository = repository;
        this.registry = registry;
        this.payloadReader = payloadReader;
        this.idempotencyStore = idempotencyStore;
        this.fingerprint = fingerprint;
        this.assembler = assembler;
        this.events = events;
    }

    /** Opening a request is draft work only: the Camunda process starts on SUBMIT, not here. */
    @Transactional
    public MerchantOnboardingView open(Actor actor) {
        MerchantOnboarding o = repository.saveAndFlush(MerchantOnboarding.open(UUID.randomUUID(), actor.id()));
        return assembler.toView(o, actor);
    }

    @Transactional(readOnly = true)
    public MerchantOnboardingView get(UUID id, Actor actor) {
        return assembler.toView(loadVisible(id, actor), actor);
    }

    public record ActionResult(MerchantOnboardingView view, boolean replayed) {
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
        String scopeKey = fingerprint.ofText(cmd.actor().id() + "\n" + cmd.onboardingId() + "\n" + cmd.idempotencyKey());
        Optional<MerchantOnboardingView> replay = idempotencyStore.replay(scopeKey, cmd.requestHash());
        if (replay.isPresent()) {
            return new ActionResult(replay.get(), true);
        }

        // 5. load; merchants only see their own requests (404, not 403, to avoid leaking ids)
        MerchantOnboarding onboarding = loadVisible(cmd.onboardingId(), cmd.actor());
        // 6. lost-update protection (412)
        if (!cmd.ifMatch().matches(onboarding.getVersion())) {
            throw new PreconditionFailedException(onboarding.getVersion());
        }
        // 7. the domain enforces the transition table (409 action-not-allowed)
        Map<String, Object> workflowVariables = handler.handleUntyped(onboarding, data, cmd.actor());
        // 8. flush now so @Version is bumped (and checked) before we build the ETag
        onboarding = repository.saveAndFlush(onboarding);

        // 9. recorded in the Spring Modulith publication log in this transaction; relayed to Camunda after commit
        events.publishEvent(new ActionAccepted(UUID.randomUUID(), onboarding.getId(), handler.action(),
                onboarding.getStatus(), workflowVariables));

        // 10. remember the response for Idempotency-Key replays, same transaction
        MerchantOnboardingView view = assembler.toView(onboarding, cmd.actor());
        idempotencyStore.remember(scopeKey, cmd.requestHash(), view);
        return new ActionResult(view, false);
    }

    private MerchantOnboarding loadVisible(UUID id, Actor actor) {
        MerchantOnboarding o = repository.findById(id).orElseThrow(() -> new OnboardingNotFoundException(id));
        if (!actor.hasRole(Roles.REVIEWER) && !o.isOwnedBy(actor.id())) {
            throw new OnboardingNotFoundException(id);
        }
        return o;
    }
}
