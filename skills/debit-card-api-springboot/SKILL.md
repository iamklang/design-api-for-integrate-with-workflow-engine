---
name: debit-card-api-springboot
description: "Implement the Debit Card Application API (OpenAPI spec v0.15.0, Option B: POST /debit-card-applications/{id}/actions with {action, data}) in Spring Boot 4.x and prove it with a black-box conformance run. Covers risk check, market conduct, PDPA, DOPA, confirm, cancel and expiry; the spec's check order; strict data; RFC 9457 catalog; If-Match 428/412; Idempotency-Key (in-progress 409, 503 never stored); RFC 9470 step-up; StepEvidence; document endpoint with Repr-Digest; PII rules; deprecation headers. Ships the spec, a tested Spring Boot 4.1.3 reference implementation and scripts/conformance.py (95 checks). Use it whenever someone wants to build, port, extend or review a server for this debit card spec, even if they only say 'implement spec v0.15.0', 'ทำ backend ตาม spec debit card', 'implement API สมัครบัตรเดบิต' or ask why their implementation fails the spec."
---

# Debit Card Application API on Spring Boot

This skill turns `assets/spec/debit-card-application.openapi.yaml` (v0.15.0) into a working Spring Boot service and proves it against the spec. `assets/reference-impl/` is a complete Spring Boot 4.1.3 implementation:
- its 24 JUnit tests pass
- `scripts/conformance.py` passes all 95 checks against it
- three planted bugs (role checked before step-up, 503 stored under the key, error detail echoing a value) were each caught by the script

Adapt that code rather than writing from memory: many rules in the spec interact, and the reference already gets the order right.

The spec is the source of truth. If the user's copy of the spec differs from `assets/spec/`, diff them first, list the differences, and implement the user's version. The skill's numbers (95 checks, step-up values, problem titles) then change with it.

## Step 0: Inspect the target

Read the build file and existing configuration before writing anything:
- **Spring Boot version.**
  - Boot 4.x matches the reference: Jackson 3 (`tools.jackson.*`), Spring Security 7, `spring-boot-starter-webmvc`, `spring-boot-starter-security-oauth2-resource-server`.
  - Boot 3.x needs the Jackson 2 package names and older starter names. That path is untested here, so say so in the report.
- **New project or existing one.**
  - New: copy `assets/reference-impl/` and rename the package if asked.
  - Existing: keep its persistence, migrations, security style and package layout. Bring the pieces in layer by layer (see the file map below).
- **Identity provider.** Production uses `spring.security.oauth2.resourceserver.jwt.issuer-uri`. The reference adds an HS256 decoder only when `debitcard.security.test-hmac-secret` is set, for tests and the conformance run.
- **Real risk engine, DOPA, account lookup.** These are ports (`application/port`). Unless the user provides the clients, keep the stubs under the `conformance` profile and leave the real adapters as a reported gap. Don't invent remote API shapes.
- **Offline machine.** If Maven can't reach the network, use `mvn -o`. Check `~/.m2` for `resilience4j-circuitbreaker` and the oauth2 resource server starter before relying on them.

## Step 1: Build by adapting the reference

File map (`com.example.debitcard`):

| Layer | Files | Spec section it implements |
|---|---|---|
| domain | `ApplicationStatus`, `ActionType` (transition table + `sensitive`), `DebitCardApplication` (aggregate, one mutator per step, evidence columns), `Evidence`, `DocumentAcceptance`, enums | Flow, StepResults, Rejection, expiry |
| application/command | one record per action + `CreateApplicationData`, `ThaiCitizenId` | request schemas, check digit |
| application/handler | one `ActionHandler` per action: `precheck` (document is current), `callExternal` (risk/DOPA under a budget), `apply` | per-step behaviour |
| application | `DebitCardApplicationService` (check order), `IdempotencyService` + record, `PayloadReader`, `ActionEnvelope`, `RequestFingerprint`, `IfMatch`, `IdempotencyKeyHeader`, `StepUpPolicy`, `ExternalCallGuard`, `DocumentCatalog`, `ApplicationViewAssembler` + `ApplicationView`, `ExpiryJob`, `DebitCardProperties`, exceptions | rules for every action call, retries, PII, documents |
| api | controller, `DocumentController`, `Problems` + `ProblemType` (catalog), `ApiExceptionHandler`, `ProblemAuthenticationEntryPoint`, `ActorResolver`, `ResponseWriter` | errors, 401, headers, deprecation |
| config | `SecurityConfig`, `ApiHeadersFilter` (no-store), `AppConfig` (Clock, scheduling) | security, caching |
| adapter/stub | risk engine, DOPA, account directory stubs (`debitcard.stubs.enabled`) | conformance contract |
| resources | `application.yaml` (all placeholders as properties), `application-conformance.yaml`, `documents/**.html` | assumptions, documents |

Keep the dependency direction `api`/`adapter` → `application` → `domain`. The domain imports no HTTP, Jackson or security types, so transitions are tested without Spring.

`references/spec-to-code.md` maps every rule in the spec to the class and line of reasoning that implements it. Read it when adapting a piece, or when a conformance check fails and you need to know where the rule lives.

## Step 2: The check order (the part most implementations get wrong)

The spec fixes this order: authentication (401) → unknown action (400) → step-up (401) → role (403) → `data` (400) → idempotency (replay, 409 or 422) → application visible (404) → `If-Match` (412) → status (409) → external check (503) → state change.

`DebitCardApplicationService.act()` follows it line by line. Several choices are not obvious, and each one is tested:
- **Step-up comes before role.** A support user without MFA sending `CONFIRM` gets 401, not 403. This leaks nothing about roles to a weak session.
- **Envelope and `data` are both strict.** An unknown top-level member gives 400 `/foo`; an unknown `data` field gives 400 `/data/x`. A missing `data` counts as `{}`, and the fingerprint uses `{action, data}`, so `{"action":"X"}` and `{"action":"X","data":{}}` are the same request.
- **Header syntax (Idempotency-Key 400, If-Match 428) is checked after `data` and before the idempotency store.** A 428 is never stored under a key, so the client can add `If-Match` and retry with the same key.
- **Idempotency runs in three transactions on purpose:**
  1. `begin()` commits an `IN_PROGRESS` row first, which is how a duplicate that arrives during a slow DOPA call sees 409.
  2. Success stores the response in the same transaction as the state change.
  3. A final 4xx is stored in its own transaction. A 503 or an unexpected error deletes the row, so the retry runs again instead of replaying a failure.
- **External calls run between two transactions.**
  - Phase 1 (read-only) checks 404 → 412 → 409 → document-is-current 400.
  - Then the risk engine or DOPA runs under its budget (3 s / 5 s) and a circuit breaker, outside any transaction.
  - Phase 2 re-loads the application, rejects with 412 if the version moved, applies the step, then `saveAndFlush` (the ETag comes from the flushed `@Version`) and stores the response.
- **Lazy expiry runs in its own transaction** before phase 1, so the `EXPIRED` transition sticks even when the call that triggered it fails.

## Step 3: Rules that are easy to get subtly wrong

- **`allowedActions` and the domain share one table (`ActionType`).** Order: the next step first, `CANCEL` last. `ACCEPT_*` entries carry `document` (id, version, sha256, href). `VERIFY_DOPA` and `CONFIRM` carry `stepUp`.
- **Problems are built once, as strings.** `Problems` renders type, title, status and detail (plus `errors`, `currentStatus` and `allowedActions`). The same bytes go out on the first call and into the idempotency store, so a replayed 412 is byte-identical. Titles come from the spec's catalog, not from the per-response examples.
- **No value in error text.** Jackson 3 messages quote the input (`from String "1990-13-45"`), so `PayloadReader` replaces them with "has the wrong type or format" and keeps only the pointer. `VerifyDopaData`, `DopaCheck` and `CreateApplicationData` override `toString()`.
- **Masking.** The account number is stored only as `******7890`. The citizen ID appears only as `x-xxxx-xxxxx-45-8`. Laser code, names and date of birth are passed to DOPA and dropped.
- **Caching.**
  - Spring Security's own `Cache-Control: no-cache, no-store, max-age=0, must-revalidate` does not equal the spec's `no-store`, so it is disabled. `ApiHeadersFilter` sets `no-store` before security runs, so 401s get it too.
  - Documents send exactly `public, max-age=31536000, immutable`. Spring's `CacheControl` builder writes the directives in a different order, so the header is set as a string.
- **401 bodies.** `BearerTokenAuthenticationEntryPoint` writes the RFC 6750 challenge with `realm="debit-card"`; the wrapper adds the problem body. A token from an OAuth client with no configured channel is 401 `invalid_token`, because evidence needs a channel.
- **Step-up.** The token needs `acr` equal to the configured value (`urn:bank:acr:mfa`) and `auth_time` within 300 s. The challenge is exactly `Bearer error="insufficient_user_authentication", acr_values="urn:bank:acr:mfa", max_age=300`.
- **Deprecation headers.** They go on every 2xx or on none, controlled by `debitcard.deprecation.enabled`. They are off by default, because the spec says they appear once `/v1` is deprecated. The conformance profile turns them on to test the format.
- **The context path is `/v1`.** `Location` and every `href` are relative (`/v1/...`) as in the spec examples, built by `ApiPaths`.

## Step 4: Boot 4 gotchas met while building the reference

- **No class-level `@Validated` on controllers.** Take headers as optional strings and validate them in the service, so the spec's order holds. Bean Validation on parameters would run before the body checks.
- **Jackson 3 API names.**
  - `JsonNode.isString()` / `asString()`, not `isTextual()` / `asText()`.
  - `propertyNames()` replaces `fieldNames()`.
  - `jsonMapper.rebuild()` returns a builder.
  - Annotations stay in `com.fasterxml.jackson.annotation`.
- **Annotation interfaces cannot hold static helper methods.** Put the check-digit routine in the nested validator class.
- **`jwt().authorities(...)` in tests takes `Collection<GrantedAuthority>`.** A `List<SimpleGrantedAuthority>` does not compile; cast each element.
- **MockMvc ignores `server.servlet.context-path`.** Use `.contextPath("/v1")` on every request and include `/v1` in the URL.
- **A test clock needs `@Primary`.** Use a `MutableClock` bean next to the app's `Clock`. Expiry and step-up age both read it.
- **Lost-race 412.** `OptimisticLockingFailureException` on flush is also rendered as 412, without an ETag because the current version is unknown.

## Step 5: Verify

Run both checks. The work is not done until both are green.

```bash
mvn -q test        # or mvn -o -q test offline
```

```bash
java -jar target/*.jar --spring.profiles.active=conformance --server.port=18080 &
python3 <this-skill>/scripts/conformance.py --base-url http://localhost:18080/v1
```

`references/conformance-contract.md` gives the full contract. In short:
- **Tokens.** The script signs HS256 tokens with the secret in `application-conformance.yaml`. Claims: `sub`, `roles`, `client_id=mobile-app`, `acr`, `auth_time`.
- **Stubs.** Their behaviour is picked by the customer id (`high`, `flaky`, `lag`) and the laser code (`JT0000000000` = mismatch).
- **Schema validation.** The script is stdlib-only. With `jsonschema` installed it also validates every body against the spec schemas; without it, it prints a WARN, so install it if you can.

Fix every FAIL. Each failing line names the rule and shows the response. Stop the server you started when done (kill the PID you launched, nothing else).

## Step 6: Report back

Write in the user's language; keep technical terms in English if they mix languages. Include:
1. **What was built:** files created or changed, and how they map to spec sections.
2. **Results:** test results and the conformance summary line (`N passed, 0 failed`).
3. **What is still a stub or a placeholder.** Read `references/production-checklist.md` and list what applies:
   - real risk/DOPA/account adapters and their HTTP timeouts
   - IdP `issuer-uri`, `acr` value and the 300 s
   - 30-day TTL, document texts, problem docs host, Flyway schema, retention of evidence and idempotency rows
   - the regulatory points the spec marks unverified
4. **Spec nuances you noticed.** For example: after expiry, a client still holding an old ETag gets 412 before it can see the 409 `EXPIRED`, because expiry bumps the version and `If-Match` is checked before status.

## Reference files

- `references/spec-to-code.md`: every spec rule, where it lives in the reference and why it is done that way. Read it when adapting a piece or chasing a failed check.
- `references/conformance-contract.md`: what the test doubles and test tokens must do so `conformance.py` can drive the API, and how to read its output.
- `references/production-checklist.md`: what to replace before go-live and the compliance points still open.
- `assets/spec/`: the OpenAPI spec (YAML and the same as JSON for the script) and the Arazzo flows.
- `assets/reference-impl/`: the tested project (`pom.xml`, `src/main`, `src/test`).
- `scripts/conformance.py`: the black-box check (`--help` for options; `--only happy,guards` runs a subset).
