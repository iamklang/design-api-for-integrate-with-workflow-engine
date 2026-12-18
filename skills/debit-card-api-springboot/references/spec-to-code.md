# Spec v0.15.0 → code map

Every rule in `assets/spec/debit-card-application.openapi.yaml`, where `assets/reference-impl` implements it, and why it is done that way. Class names are under `com.example.debitcard`.

## Contents
1. Flow and statuses
2. Request handling and check order
3. Idempotency-Key
4. If-Match / ETag
5. Step-up (RFC 9470)
6. External checks, retries, time budgets
7. Expiry
8. Documents
9. Responses: view, allowedActions, progress, evidence
10. Personal data
11. Errors (RFC 9457 catalog)
12. Caching and deprecation headers
13. Security and channel

## 1. Flow and statuses

| Spec | Code | Notes |
|---|---|---|
| Flow table, final statuses | `domain.ActionType`, `domain.ApplicationStatus.isFinal()` | One enum holds `from` statuses and `sensitive`. Both `assertAllowedFrom` (409) and `allowedIn` (allowedActions) read it. |
| HIGH risk → `REJECTED` / `HIGH_RISK` | `DebitCardApplication.recordRiskCheck` | Risk step counts as completed (`completedSteps = 1`), matching the spec's RejectedHighRisk example. |
| DOPA mismatch stays, 3rd mismatch → `REJECTED` / `DOPA_ATTEMPTS_EXCEEDED` | `recordDopaCheck` | A mismatch is a 200 and still bumps `@Version` (state changed). A match keeps `attemptsRemaining` as it is (example shows 2 after one mismatch). |
| Cancel from any non-final status | `ActionType.CANCEL`, `cancel()` | `reason` max 500. |
| `progress` | `completedSteps` column | Derived from the highest step passed, not from the status alone, so REJECTED/EXPIRED keep their progress as in the examples. `totalSteps` = 5, not a const in the schema. |

## 2. Request handling and check order

`application.DebitCardApplicationService.act()`:

1. **Authentication.** Spring Security plus `ProblemAuthenticationEntryPoint` (401 `unauthorized`). `ActorResolver` turns the JWT into `Actor`; an unknown OAuth client gives 401 `invalid_token`.
2. **Envelope.** `ActionEnvelope.read`: the body must be an object with a string `action`. A missing or null `data` becomes `{}`.
3. **Unknown action.** `ActionHandlerRegistry.resolve` → 400 `unknown-action`.
4. **Step-up.** `StepUpPolicy.check` → 401 `step-up-required`.
5. **Role.** `handler.allowedRoles()` → 403 `forbidden-action`.
6. **Unknown envelope members.** 400 `invalid-payload` at `/member`.
7. **`data`.** `PayloadReader.read(..., "/data")`: a strict mapper, then Bean Validation, then 400 with pointers.
8. **Idempotency-Key syntax.** `IdempotencyKeyHeader.parse` → 400 `idempotency-key-missing` / `invalid-idempotency-key`.
9. **If-Match present.** `IfMatch.parse` → 428.
10. **Idempotency store.** `IdempotencyService.begin` → replay, 409 in-progress, or 422.
11. **`perform()`:**
    - lazy expiry (own transaction)
    - phase 1: 404, 412, 409, `precheck` 400
    - `callExternal`: 503
    - phase 2: reload, 412 if the version moved, `apply`, `saveAndFlush`, store the response

Create (`create()`) uses the same machinery: role 403 → body 400 (pointers without `/data`) → key → idempotency → account ownership 400 `/accountNumber` → insert. The scope key is `customer + "create" + key`.

GET runs lazy expiry, then the 404 visibility check. Another customer's id gives 404, never 403. A non-UUID id is 404 too (`handleTypeMismatch`).

## 3. Idempotency-Key

| Spec | Code |
|---|---|
| Structured Field String in quotes, 8–128 of `A-Za-z0-9_-:.` | `IdempotencyKeyHeader` regex `^"([A-Za-z0-9_\-:.]{8,128})"$` |
| Fingerprint = SHA-256 of whole body, keys sorted | `RequestFingerprint.of` with `JsonNodeFeature.WRITE_PROPERTIES_SORTED`; actions fingerprint `ActionEnvelope.normalized()` |
| Scope = caller + application (+ key) | `sha256(customerId \n applicationId \n key)` as the row id |
| Kept 24 h, then new | `begin()` restarts a row older than `retention`; `purgeExpired()` deletes old rows hourly |
| Same key + same body → replay | stored `StoredResponse` (status, content type, body, ETag, Location) written back with `Idempotent-Replayed: true` |
| Same key + different body → 422 | hash compare in `begin()` |
| Same key while running → 409 | `IN_PROGRESS` row committed by `begin()` before any work |
| 503 not stored | `runRemembered()`: `Problems.renderFinal` returns empty for 503 and 409 in-progress → `abandon()` deletes the row |
| Final 4xx stored | `renderFinal` → `complete()` in its own transaction |
| Crash mid-call | an `IN_PROGRESS` row older than `in-progress-timeout` (60 s) is taken over |

Why the row is committed first: if the `IN_PROGRESS` marker were in the same transaction as the work, a duplicate request could not see it until commit, so both would call DOPA.

## 4. If-Match / ETag

- The ETag is the JPA `@Version` in quotes (`"3"`), taken after `saveAndFlush`. `save()` alone can leave it one version behind.
- `IfMatch.parse`: `*` matches anything; a weak tag `W/"3"` never matches (strong comparison, RFC 9110 §13.1.1). Several tags can be listed.
- 412 carries the current `ETag` header. A version change between phase 1 and phase 2 is also 412.

## 5. Step-up (RFC 9470)

- `ActionType.sensitive()` is true for `VERIFY_DOPA` and `CONFIRM`.
- `StepUpPolicy`: `acr` must equal `debitcard.step-up.acr`, and `auth_time` must not be older than `max-age`. Up to 60 s of clock skew into the future is allowed.
- The 401 header is exactly `Bearer error="insufficient_user_authentication", acr_values="urn:bank:acr:mfa", max_age=300`.
- Nothing is stored on a step-up 401, because it happens before idempotency. The client logs in again and resends with the same key, as the spec says.
- `allowedActions[].stepUp = {acrValues, maxAge}` comes from the same policy values.

## 6. External checks, retries, time budgets

- `ExternalCallGuard.call(name, budget, supplier)`:
  - Resilience4j `CircuitBreaker` (window 10, minimum 5 calls, 50 % failures, open for 30 s)
  - the call runs on a virtual thread and the guard waits `budget`
  - on timeout, error or an open breaker: `DependencyUnavailableException` → 503 with `Retry-After: 5`
- Budgets come from `debitcard.external.risk-timeout` (3 s) and `dopa-timeout` (5 s). The server answers within 8 s in the worst case.
- Real adapters must also set HTTP connect/read timeouts below the budget, so the abandoned thread ends.
- The call happens outside any transaction, so no database connection waits on DOPA.
- A DOPA 503 does not count an attempt: the aggregate is only touched after a result.

## 7. Expiry

- `expiresAt = createdAt + application-ttl` (P30D). It is fixed and does not move when a step completes.
- `ExpiryJob.sweep()` runs every minute on due ids. `expireIfDue` also runs lazily before GET and before actions, in its own transaction.
- Final statuses drop `expiresAt` (`moveTo`). The view also hides it for final statuses.
- Nuance: expiry bumps `@Version`. A client holding an old ETag therefore gets 412 first; after re-reading it sees `EXPIRED` with `allowedActions: []`. An action with the current ETag gets 409 `currentStatus: EXPIRED`.

## 8. Documents

- `DocumentCatalog` loads `classpath:documents/{id}/{version}.html` for each configured product and for the PDPA notice, and computes the SHA-256 of the exact bytes. It fails at startup if a file is missing.
- `GET /documents/{id}/{version}` returns:
  - `text/html;charset=UTF-8`
  - `ETag: "<hex>"`
  - `Repr-Digest: sha-256=:<base64>:`
  - `Cache-Control: public, max-age=31536000, immutable`
  - Unknown id or version: 404 `not-found`. It needs a token (401 otherwise).
- `precheck` (`DocumentChecks.requireCurrent`) compares `documentId`, `documentVersion` and `documentDigest` with the current document for the application's card product. Each mismatch gives 400 at its own field. It runs after the status check because the current document depends on the application.
- PDPA: every `purposeCode` must be known (unknown → 400 at `/data/purposes/i/purposeCode`) and listed at most once. `CARD_ISSUANCE` must be granted (400 `/data/purposes`).

## 9. Responses

- `ApplicationView` mirrors `DebitCardApplication` member by member in spec order. `@JsonInclude(NON_NULL)` leaves out absent steps, `rejection`, `expiresAt`, `referenceId`, `document` and `stepUp`.
- `steps.*.evidence = {channel, actor, requestId}` comes from `ActionContext.evidence()`:
  - `channel` from the token's OAuth client
  - `actor` = `sub`
  - `requestId` = the unquoted Idempotency-Key
- Timestamps are `Instant` truncated to milliseconds, serialized as RFC 3339 by Jackson 3's defaults.

## 10. Personal data

| Rule | Code |
|---|---|
| `writeOnly` fields never in responses | the view has no such fields; masked values only |
| Use, then drop | `VerifyDopaHandler` passes `DopaCheck` to the port; the aggregate stores result, masked id, reference and time |
| Not in logs | no body logging configured; `toString()` overrides on `VerifyDopaData`, `DopaCheck` and `CreateApplicationData`; the 500 handler logs the exception type and stack only |
| Not in the idempotency store | the row holds the fingerprint and the response only |
| Errors name the field, not the value | `PayloadReader.safeDetail`; Bean Validation messages (`must match "..."`) quote the rule, not the input |
| Not cached | `ApiHeadersFilter` sets `no-store` |

## 11. Errors

`api.ProblemType` is the spec catalog: 14 slugs with status and title. `api.Problems.render` maps each exception to a body and headers:
- 401 step-up and unknown client: `WWW-Authenticate`
- 412: `ETag`
- 503: `Retry-After`

`problem-base-uri` (default `https://api.example.com/problems/`) is a property, because the spec's host is a placeholder.

Framework errors:
- unreadable body: 400 `invalid-payload` with pointer `""`
- type mismatch on the path: 404
- anything unexpected: a generic 500 `about:blank` with no detail

## 12. Caching and deprecation headers

- `ApiHeadersFilter` (highest precedence) sets `Cache-Control: no-store` for `/debit-card-applications/**`. Spring Security's cache headers are disabled in `SecurityConfig`.
- `ResponseWriter.addDeprecation` adds `Deprecation`, `Sunset` and `Link` to every 2xx (including documents and replays) when `debitcard.deprecation.enabled=true`.

## 13. Security and channel

- `SecurityConfig` makes the API an OAuth2 resource server with JWT. Roles come from the `roles` claim with prefix `ROLE_`.
- The application paths and `/documents/**` require authentication; everything else is `denyAll`. Error dispatches are permitted.
- `debitcard.channels` maps OAuth client ids to `MOBILE_APP` / `INTERNET_BANKING` / `BRANCH`.
- The test-only HS256 decoder exists only when `debitcard.security.test-hmac-secret` is set.
