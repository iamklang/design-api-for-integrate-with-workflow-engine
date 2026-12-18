package com.example.debitcard.application;

import com.example.debitcard.application.command.ActionData;
import com.example.debitcard.application.command.CreateApplicationData;
import com.example.debitcard.application.port.AccountDirectory;
import com.example.debitcard.domain.ActionNotAllowedException;
import com.example.debitcard.domain.DebitCardApplication;
import com.example.debitcard.domain.DebitCardApplicationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The spec's check order in one place:
 * authentication (filter) -> unknown action 400 -> step-up 401 -> role 403 -> data 400 -> headers 400/428
 * -> idempotency (replay, 409, 422) -> visible 404 -> If-Match 412 -> status 409 -> document check 400
 * -> external call 503 (outside any transaction) -> state change + stored response (one transaction).
 */
@Service
public class DebitCardApplicationService {

    public record Outcome(StoredResponse response, boolean replayed) {
    }

    public record CreateRequest(JsonNode body, String idempotencyKey, Actor actor) {
    }

    public record ActionRequest(UUID applicationId, JsonNode body, String ifMatch, String idempotencyKey, Actor actor) {
    }

    private final DebitCardApplicationRepository repository;
    private final ActionHandlerRegistry registry;
    private final PayloadReader payloadReader;
    private final RequestFingerprint fingerprint;
    private final IdempotencyService idempotency;
    private final StepUpPolicy stepUp;
    private final ApplicationViewAssembler assembler;
    private final AccountDirectory accounts;
    private final ProblemRenderer problems;
    private final ApiPaths paths;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final DebitCardProperties properties;
    private final TransactionTemplate tx;

    public DebitCardApplicationService(DebitCardApplicationRepository repository, ActionHandlerRegistry registry,
                                       PayloadReader payloadReader, RequestFingerprint fingerprint,
                                       IdempotencyService idempotency, StepUpPolicy stepUp,
                                       ApplicationViewAssembler assembler, AccountDirectory accounts,
                                       ProblemRenderer problems, ApiPaths paths, JsonMapper jsonMapper, Clock clock,
                                       DebitCardProperties properties, PlatformTransactionManager tm) {
        this.repository = repository;
        this.registry = registry;
        this.payloadReader = payloadReader;
        this.fingerprint = fingerprint;
        this.idempotency = idempotency;
        this.stepUp = stepUp;
        this.assembler = assembler;
        this.accounts = accounts;
        this.problems = problems;
        this.paths = paths;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.properties = properties;
        this.tx = new TransactionTemplate(tm);
    }

    // ---------------------------------------------------------------- create

    public Outcome create(CreateRequest in) {
        requireCustomer(in.actor(), "creating an application");
        CreateApplicationData data = payloadReader.read(in.body(), CreateApplicationData.class, "", "request body");
        String key = IdempotencyKeyHeader.parse(in.idempotencyKey());
        String scope = RequestFingerprint.ofText(in.actor().customerId() + "\ncreate\n" + key);
        Optional<StoredResponse> replay = idempotency.begin(scope, fingerprint.of(in.body()));
        if (replay.isPresent()) {
            return new Outcome(replay.get(), true);
        }
        return runRemembered(scope, () -> {
            if (!accounts.isOwnedBy(in.actor().customerId(), data.accountNumber())) {
                throw InvalidPayloadException.at("/accountNumber", "is not an account of the caller");
            }
            return tx.execute(status -> {
                Instant now = now();
                DebitCardApplication app = repository.saveAndFlush(DebitCardApplication.open(UUID.randomUUID(),
                        in.actor().customerId(), data.accountNumber(), data.cardProductCode(), now, properties.applicationTtl()));
                StoredResponse r = json(201, app, in.actor(), paths.application(app.getId()));
                idempotency.completeInCurrentTransaction(scope, r);
                return r;
            });
        });
    }

    // ---------------------------------------------------------------- read

    public Outcome get(UUID id, Actor actor) {
        expireIfDue(id);
        return new Outcome(tx.execute(status -> json(200, loadVisible(id, actor), actor, null)), false);
    }

    // ---------------------------------------------------------------- actions

    public Outcome act(ActionRequest in) {
        ActionEnvelope envelope = ActionEnvelope.read(in.body());
        ActionHandler<?> handler = registry.resolve(envelope.action());          // 400 unknown-action
        stepUp.check(handler.action(), in.actor());                              // 401 step-up-required
        if (!in.actor().hasAnyRole(handler.allowedRoles())) {                     // 403 forbidden-action
            throw new ActionForbiddenException(handler.action().name());
        }
        List<InvalidPayloadException.FieldProblem> extra = ActionEnvelope.unknownMembers(in.body());
        if (!extra.isEmpty()) {
            throw new InvalidPayloadException("The request body is invalid.", extra);
        }
        ActionData data = payloadReader.read(envelope.data(), handler.dataType(), "/data",
                "data for " + handler.action().name());                          // 400 invalid-payload
        String key = IdempotencyKeyHeader.parse(in.idempotencyKey());            // 400 missing / invalid key
        IfMatch ifMatch = IfMatch.parse(in.ifMatch());                           // 428

        String scope = RequestFingerprint.ofText(in.actor().customerId() + "\n" + in.applicationId() + "\n" + key);
        Optional<StoredResponse> replay = idempotency.begin(scope, fingerprint.of(envelope.normalized()));
        if (replay.isPresent()) {
            return new Outcome(replay.get(), true);                              // same key + same body
        }
        ActionContext ctx = new ActionContext(in.actor(), key, now());
        return runRemembered(scope, () -> perform(in.applicationId(), handler, data, ifMatch, ctx, scope));
    }

    private StoredResponse perform(UUID id, ActionHandler<?> handler, ActionData data, IfMatch ifMatch,
                                   ActionContext ctx, String scope) {
        expireIfDue(id);
        // Phase 1 (read): visibility, If-Match, status, document checks. Nothing is written.
        DebitCardApplication snapshot = tx.execute(status -> {
            DebitCardApplication app = loadVisible(id, ctx.actor());              // 404
            if (!ifMatch.matches(app.getVersion())) {
                throw new PreconditionFailedException(app.getVersion());         // 412
            }
            requireAllowed(handler, app, ctx.actor());                           // 409
            handler.precheckUntyped(app, data);                                  // 400 (document is not current)
            return app;
        });
        // External call with its time budget, outside any transaction.          // 503
        Object external = handler.callExternalUntyped(snapshot, data, ctx);
        // Phase 2 (write): state change, flush (@Version), response stored under the key, one commit.
        return tx.execute(status -> {
            DebitCardApplication app = loadVisible(id, ctx.actor());
            if (app.getVersion() != snapshot.getVersion()) {
                throw new PreconditionFailedException(app.getVersion());         // lost a race: 412
            }
            requireAllowed(handler, app, ctx.actor());
            handler.applyUntyped(app, data, external, ctx);
            app = repository.saveAndFlush(app);
            StoredResponse r = json(200, app, ctx.actor(), null);
            idempotency.completeInCurrentTransaction(scope, r);
            return r;
        });
    }

    /** Runs the work; stores a final 4xx under the key, forgets the key on 503 or an unexpected error. */
    private Outcome runRemembered(String scope, java.util.function.Supplier<StoredResponse> work) {
        try {
            return new Outcome(work.get(), false);
        } catch (RuntimeException e) {
            Optional<StoredResponse> fin = problems.renderFinal(e);
            if (fin.isPresent()) {
                idempotency.complete(scope, fin.get());
            } else {
                idempotency.abandon(scope);
            }
            throw e;
        }
    }

    private void requireAllowed(ActionHandler<?> handler, DebitCardApplication app, Actor actor) {
        try {
            handler.action().assertAllowedFrom(app.getStatus());
        } catch (ActionNotAllowedException e) {
            throw new ActionNotAllowedNowException(e.getMessage(), e.currentStatus(), assembler.allowedActionNames(app, actor));
        }
    }

    /** Lazy expiry: the scheduled job may not have run yet. Own transaction, so it sticks even if the call fails. */
    public void expireIfDue(UUID id) {
        tx.executeWithoutResult(status -> repository.findById(id).ifPresent(app -> {
            if (app.expireIfDue(now())) {
                repository.saveAndFlush(app);
            }
        }));
    }

    private DebitCardApplication loadVisible(UUID id, Actor actor) {
        DebitCardApplication app = repository.findById(id).orElseThrow(ApplicationNotFoundException::new);
        if (!app.isOwnedBy(actor.customerId())) {
            throw new ApplicationNotFoundException(); // another customer's application: 404, not 403
        }
        return app;
    }

    private void requireCustomer(Actor actor, String what) {
        if (!actor.roles().contains(Roles.CUSTOMER)) {
            throw new ActionForbiddenException(what);
        }
    }

    private StoredResponse json(int status, DebitCardApplication app, Actor actor, String location) {
        String body = jsonMapper.writeValueAsString(assembler.toView(app, actor));
        return new StoredResponse(status, "application/json", body, IfMatch.etagOf(app.getVersion()), location);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
