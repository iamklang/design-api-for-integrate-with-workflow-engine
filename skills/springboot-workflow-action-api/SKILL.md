---
name: springboot-workflow-action-api
description: "Build or extend a status-driven workflow REST API in a Spring Boot project using one action endpoint (POST /{resource}/{id}/actions with body {\"action\": ..., \"data\": {...}}), the \"Option B\" design. It covers the transition table, handler registry, strict two-phase JSON binding, RFC 9457 errors with JSON Pointers, If-Match/ETag (428/412), Idempotency-Key (422), per-action roles with Spring Security, allowedActions in responses, and an optional Camunda 8 hand-off through a Spring Modulith outbox. Ships a tested Spring Boot 4.1 reference project to adapt. Use it whenever someone wants an API for a multi-step application, onboarding, claim, approval, order or case flow with statuses, steps that submit different payloads, a final confirm/submit step, Jira-style transitions, \"allowedActions\", a state machine behind REST, or a REST front for a Camunda 8 process, even if they never say \"Option B\" (e.g. \"ทำ API workflow แบบ submit ทีละ step แล้ว confirm\", \"endpoint เดียวรับ action\", \"status-driven API กับ camunda\")."
---

# Workflow action API (Option B) for Spring Boot

This skill turns a workflow description (statuses, actions, who may do what, what each action carries) into working Spring Boot code with tests. The design comes from a researched and measured report. Every pattern below exists in `assets/reference-impl/`, a Spring Boot 4.1.3 project whose 30 tests pass, so adapt that code rather than writing from memory. Its details were checked against Spring Boot 4 behaviour, and several of them are easy to get wrong.

## The design in one paragraph

Spring binds only the envelope `{action, data: JsonNode}`. The service then runs one ordered pipeline:
1. Resolve the action to a handler (unknown → 400).
2. Check the caller's role for that action (403).
3. Bind `data` to that action's record with a strict copy of the `JsonMapper` and run Bean Validation (400 with `/data/...` pointers).
4. Replay or reject by `Idempotency-Key` (replay, or 422).
5. Load the aggregate and hide other users' resources (404).
6. Compare `If-Match` with `@Version` (412).
7. Let the aggregate apply the transition from a single enum table (409).
8. `saveAndFlush`.
9. Publish a domain event.
10. Store the response for idempotency, all in one transaction.

A Spring Modulith listener tells Camunda after commit. Responses carry an `ETag` and `allowedActions`, computed from the same transition table and filtered by the caller's roles.

## Step 0: Check fit and inspect the project

**Is Option B right?** It pays off when actions are data: the client asks what it may do and sends an action name back, the set of actions varies by status or role, or the API is an internal BFF. If the steps are fixed and external clients want typed per-step endpoints from codegen, recommend per-step endpoints instead (for example `PUT /{id}/income`). Say why in one or two sentences and let the user choose. Also mention that Zalando guideline #138 ("avoid actions") forbids this style, in case the organisation follows Zalando.

**Inspect before writing.** Read the build file and existing config:
- **Spring Boot version.** Boot 4.x matches the reference: Jackson 3 under `tools.jackson.*`, Spring Security 7 and `spring-boot-starter-webmvc`. For Boot 3.x, see "Boot 3 adaptation" in `references/design-and-contract.md`; that path is untested, so say so.
- **Persistence.** The reference uses JPA. Keep the user's database and migrations; with Flyway or Liquibase, add tables for the aggregate, `idempotency_record` and `event_publication`.
- **Security.** Reuse the existing `SecurityFilterChain` style (JWT resource server, etc.) and only map the principal to an `Actor(id, roles)`.
- **Spring Modulith and Camunda.** Add them only if the user wants the workflow hand-off. The outbox is still worth keeping for any after-commit side effect.

## Step 1: Pin down the workflow spec

Write the spec as a table before writing code, because everything else derives from it. If the user gave only a rough idea, propose the table, state your assumptions, and continue. Don't stall on questions you can answer with a sensible default.

| action | allowed from status | target status | roles | `data` fields + constraints | tells workflow engine? |
|---|---|---|---|---|---|

Conventions that worked:
- Actions are UPPER_SNAKE verbs (`SUBMIT_INCOME`, `CONFIRM`, `CANCEL`).
- Re-submitting the current step is allowed (`from` includes the step's own status), so users can fix a step.
- Only milestones (confirm/submit, cancel, approve) go to the engine. Draft step data stays in the API database, so the BPMN doesn't mirror screen order.
- Officers/reviewers usually see every record; applicants see only their own. A non-owner gets 404, not 403.

## Step 2: Build by adapting the reference project

Copy from `assets/reference-impl/src/...` and rename (`loan`/`LoanApplication` → the user's resource). File map:

| Layer | Files to adapt | What changes |
|---|---|---|
| domain | `LoanStatus`, `ActionType`, `LoanApplication`, `ActionNotAllowedException`, events, repository | statuses, the transition table, aggregate fields and one mutator per action |
| application/command | `ActionData` (sealed) + one record per action | payload fields and Bean Validation |
| application/handler | one `ActionHandler<D>` per action | roles, which mutator to call, workflow variables |
| application | `ActionHandlerRegistry`, `ActionPayloadReader`, `RequestFingerprint`, `IdempotencyStore`/`Record`, `VersionPrecondition`, `LoanApplicationService`, view + assembler, `Actor`, `Roles`, exceptions | mostly copy as is; rename the service and view |
| api | `ActionRequest`, controller, `ApiExceptionHandler`, `ProblemTypes`, `PreconditionRequiredException` | paths, problem type base URI |
| config | `SecurityConfig`, `ClockConfig` | merge with the user's security setup |
| adapter/camunda | `WorkflowPort` (in application/port), `CamundaWorkflowAdapter`, `WorkflowEventRelay` | process id, message names; skip if there is no engine |

Keep the package direction: `api` and `adapter` depend on `application`, which depends on `domain`. The domain never imports HTTP, Jackson or Camunda types, so the transition rules stay testable without Spring.

## Step 3: Keep the pipeline order

The order in `LoanApplicationService.execute()` is deliberate. If you restructure the code, keep each step in place:

1. **Resolve action before anything else.** An unknown name gets 400 `unknown-action` with `supportedActions`.
2. **Role check before binding `data`.** It needs no database, and callers without the right don't get to learn validation rules.
3. **Bind and validate `data` next.** Error pointers come out as `/data/field` and `/data/list/1`.
4. **Idempotency replay before loading or checking status.** A retry after a timeout must get the original response, not a 409 because the status has moved on.
5. **Visibility, then `If-Match`, then the domain transition.**
6. **`saveAndFlush()` before building the response.** Otherwise the ETag is one version behind the database. This was measured: `save()` returned `"0"` after the first change.
7. **Publish the event and store the idempotency record in the same transaction.** Commit or rollback then covers state, outbox and replay together.

## Step 4: Invariants (and why)

1. **One transition table (an enum with `from`, `target`, `notifiesWorkflow`).** Use it both to enforce transitions and to build `allowedActions`. Two sources would drift, and the API would advertise actions the domain then rejects.
2. **Strict binding only for `data`.** Use `jsonMapper.rebuild().enable(FAIL_ON_UNKNOWN_PROPERTIES)` and keep the global mapper lenient. Jackson 3 ignores unknown fields by default, so a field meant for another action would vanish silently with 200.
3. **Hash the whole body (`action` + `data`, keys sorted with `JsonNodeFeature.WRITE_PROPERTIES_SORTED`) for the fingerprint.** The IETF draft leaves the fingerprint to the server and warns that a partial fingerprint treats requests that differ outside it as the same request.
4. **Scope the idempotency key to actor + resource id + key.** Then two users cannot collide.
5. **Require `If-Match`: missing → 428, mismatch → 412 with the current `ETag`.** Use strong comparison only; `W/` tags never match and `*` matches anything. A lost race at flush (`OptimisticLockingFailureException`) is also 412.
6. **Make every error RFC 9457 `application/problem+json` with a stable `type` URI.** Clients switch on `type`; `errors[]` carries `pointer` (body) or `header`.
7. **Never call the workflow engine inside the use-case transaction.** Publish a domain event and let `@ApplicationModuleListener` call the engine after commit. A failed call leaves the publication incomplete so it can be resubmitted.
8. **Fail fast at startup if an `ActionType` has no handler or two handlers.** The registry constructor enforces this.

## Step 5: Measured gotchas (Spring Boot 4.1.3)

- **No class-level `@Validated` on the controller.** With it, header constraints run through AOP and throw `ConstraintViolationException`, which surfaces as a server error instead of a 400. Spring docs also say to remove it to use built-in method validation.
- **Override `handleHandlerMethodValidationException`.** When any parameter has a direct constraint (such as `@Pattern` on `Idempotency-Key`), `@Valid @RequestBody` errors also arrive as `HandlerMethodValidationException`, not `MethodArgumentNotValidException`. Map both to the same `errors[]` shape.
- **Jackson stops at the first binding error.** Bean Validation errors on other fields come back only on the next attempt. Accept this, or bind to a lenient tree first if users complain.
- **A missing required header gives Spring's default ProblemDetail without `type`.** Override `handleServletRequestBindingException` if every error needs a `type`.
- **Concurrent requests with the same key and `If-Match` don't reach the idempotency primary key.** The loser fails on `@Version` and gets 412. Tell clients to retry with the same key, which then replays. Keep the `DataIntegrityViolationException` → 409 handler as a safety net.
- **The Modulith JPA outbox column is only 255 characters.** `JpaEventPublication.serializedEvent` has a plain `@Column`, so a Hibernate-generated schema makes `serialized_event VARCHAR(255)`. An event with workflow variables or free text fails to insert (`Value too long for column`), and the action returns 500. Copy `assets/reference-impl/src/main/resources/META-INF/orm.xml`, which widens the column to CLOB/text. With Flyway or Liquibase, create `event_publication` yourself with a TEXT column. Measured: a 2,000-character event fails without the file and passes with it.
- **`@ApplicationModuleListener` runs async without `@EnableAsync`.** Modulith's auto-configuration enables it when no async config exists. If the app has its own async config, check that the listener is still async.
- **`requestMatchers(String)` in Spring Security 7 builds `PathPatternRequestMatcher`.** Permit error pages with `dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()`.
- **Framework 7.0.x fills ProblemDetail `instance` with the request path; 7.1+ no longer does.** Don't assert on `instance` in tests if the project will upgrade.

## Step 6: Workflow engine (optional)

If the user wants Camunda 8, read `references/camunda-outbox.md`. In short:
- Start the process from the "opened" event.
- Publish a message for each milestone with `correlationKey = resource id`, `messageId = event id` and a TTL.
- Enable business-ID uniqueness on the cluster and treat `ALREADY_EXISTS` from a duplicate start as success, because listeners are at-least-once.
- In tests set `camunda.client.enabled=false`, put `@ConditionalOnProperty` on the adapter and `@MockitoBean` the port.

## Step 7: Test, then verify

Port the reference tests (see `references/testing.md` for the matrix):
- domain transition tests
- payload reader tests (unknown field, type mismatch, list element pointer)
- fingerprint key-order test
- registry fail-fast test
- a MockMvc contract test covering 200/400/403/404/409/412/422/428 and `allowedActions` per role
- an outbox test (async thread, failure then resubmit)
- an optimistic-lock race test

Then run both:

```bash
mvn -q test            # or ./gradlew test
python3 <this-skill>/scripts/check_invariants.py <project-root>
```

The script statically checks the invariants and the gotchas above (strict mapper, no class-level `@Validated`, `saveAndFlush`, 428/412/422 mappings, problem `type`s, engine calls outside `@Transactional`). Fix every FAIL. For each WARN, either fix it or explain in your answer why it doesn't apply.

## Step 8: Report back

Tell the user, in their language (keep technical terms in English if they mix languages):
1. the workflow spec table you implemented
2. the endpoint contract (request example, error catalogue)
3. the files created or changed
4. the test results and the check-script result
5. what is not verified (for example, no real Camunda broker, Boot 3 adaptations, in-flight 409, retention jobs for `idempotency_record` and event publications)

## Reference files

- `references/design-and-contract.md`: the design concepts with sources, full error catalogue, request and response examples, anti-patterns and the Boot 3 adaptation notes. Read it when writing the contract or explaining choices.
- `references/camunda-outbox.md`: the adapter, relay, message rules, business-ID uniqueness and resubmission. Read it only when a workflow engine is in scope.
- `references/testing.md`: the test matrix and helper patterns (MockMvc actors, timeout verification of async listeners).
- `assets/reference-impl/`: the full tested project (`pom.xml`, `src/main`, `src/test`).
