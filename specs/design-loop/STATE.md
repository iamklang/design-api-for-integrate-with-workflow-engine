# Design loop: debit card application API

Iterative improvement of `specs/debit-card-application.openapi.yaml`. Each iteration picks the weakest criterion, makes one focused change, validates with `specs/validate_spec.py` and regenerates `specs/debit-card-application.html`.

**Stop rule:** every criterion at 5, or two iterations in a row with no meaningful improvement.
**Scope:** local changes in `specs/` only; nothing committed or pushed.

## Rubric (1 = weak, 5 = strong)

| Criterion | What a 5 looks like |
|---|---|
| Standards conformance | Validator passes; every HTTP/error/idempotency rule traced to an RFC or draft section |
| Client ergonomics | A client can drive the whole flow from responses alone: what to send next, what each step needs, clear outcomes |
| Consistency and naming | One naming scheme for actions, statuses, steps, fields and problem types |
| Security and PII minimisation | Only needed PII collected, never echoed in full, logging/retention rules stated, no ID leaks |
| Resilience | Idempotent retries, external checks with timeouts and a defined retry path, no stuck states |
| Regulatory traceability and evidence | Every acceptance/consent/check is provable later: what was shown, which version, when, through which channel, by whom |
| Evolvability | New steps/fields/actions can be added without breaking existing clients; versioning policy stated |
| Examples and testability | Every action, outcome and error has an example; negative cases are checked automatically |

## Baseline (iteration 0, spec v0.2.0)

| Criterion | Score | Why |
|---|---|---|
| Standards conformance | 4 | 107 checks pass; problem type URIs are placeholders; Idempotency-Key is still a draft |
| Client ergonomics | 3 | `allowedActions` lists what is next, but not what data it needs; no progress indicator |
| Consistency and naming | 4 | Mostly consistent; step names and action names differ slightly (PDPA) |
| Security and PII minimisation | 3 | Masked ID and account; no stated rules on logging, retention, or what DOPA inputs are stored |
| Resilience | 3 | Retries via Idempotency-Key and 503; external checks are synchronous with no timeout budget or async path |
| Regulatory traceability and evidence | 2 | Only version and timestamp are stored; no proof of the exact document shown or of the channel |
| Evolvability | 3 | `/v1` in the URL; closed enums and `oneOf` mean a new action can break generated clients; no policy stated |
| Examples and testability | 4 | Examples for every action and outcome; negative cases automated; no end-to-end sequence |

## Iterations

### Iteration 1 (spec v0.3.0): regulatory traceability 2 → 4

**Changed:**
- `ACCEPT_MARKET_CONDUCT` and `ACCEPT_PDPA_CONSENT` now require `documentDigest`, a lowercase hex SHA-256 of the exact document bytes the client displayed (new schema `DocumentDigest`). The server compares it with the digest of the current version; a mismatch gives 400 at `/data/documentDigest`.
- Step results `marketConduct` and `pdpaConsent` keep `documentDigest` and a server-recorded `evidence` object (`AcceptanceEvidence`: `acceptedAt`, `channel` from the token's OAuth client, `acceptedBy` from the token subject). The client cannot supply evidence.
- The regulatory note on BoT market conduct now says what is kept and what still needs confirming (device/IP, retention).

**Why:** a version string alone cannot prove which text the customer saw: if a document is edited without a version bump, the record still looks valid. A digest of the displayed bytes plus server-side time, channel and actor makes each acceptance provable later.

**Sources:**
- SHA-256: NIST FIPS 180-4, Secure Hash Standard (https://csrc.nist.gov/pubs/fips/180-4/upd1/final) [Official, from prior knowledge; not fetched this iteration]
- Need for evidence of acceptance under BoT market conduct and PDPA: [Unverified]; listed in the spec's regulatory points.

**Validation:** 113 checks pass (was 107). New negative cases: market conduct without `documentDigest`, PDPA consent with a malformed digest. New standards check: both acceptance results keep `documentDigest` and `evidence`.

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 3 |
| Consistency and naming | 4 |
| Security and PII minimisation | 3 |
| Resilience | 3 |
| Regulatory traceability and evidence | 4 (DOPA and risk checks still lack an evidence record) |
| Evolvability | 3 |
| Examples and testability | 4 |

### Iteration 2 (spec v0.4.0): client ergonomics 3 → 4

**Changed:**
- `AllowedAction` gains an optional `document` (new schema `DocumentRef`: `id`, `version`, `sha256`, `href`) on `ACCEPT_MARKET_CONDUCT` and `ACCEPT_PDPA_CONSENT`. The client displays the document at `href` and echoes `id`, `version` and `sha256` back in `data`.
- `DebitCardApplication` gains a required `progress` (`completedSteps`, `totalSteps: 5`), derived from `status`.
- New example `MarketConductAcceptedApplication` (status after step 2), so every step now has a response example.

**Why:** iteration 1 made `documentDigest` required, but the API gave the client no way to learn which document, version or digest to send; clients would have had to hard-code them and break on every document update. The response now tells the client exactly what the next step needs (the HATEOAS idea already used by `allowedActions`), and `progress` removes the need to map statuses to step numbers on the client.

**Sources:**
- Design reasoning (driving the client from the response, as `allowedActions` already does): [Inference], no external standard defines this shape.
- `/v1/documents/...` is served by a document service that this spec does not define: [Open], it needs its own spec.

**Validation:** 126 checks pass (was 113). New checks: progress matches status in every example; every document action in an example advertises its document; the advertised digest equals the digest in the matching request example.

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 4 (document service not specified; no machine-readable link from an action to its `data` schema) |
| Consistency and naming | 4 |
| Security and PII minimisation | 3 |
| Resilience | 3 |
| Regulatory traceability and evidence | 4 |
| Evolvability | 3 |
| Examples and testability | 4 |

### Iteration 3 (spec v0.5.0): security and PII minimisation 3 → 4

**Changed:**
- New `info.description` section "Personal data handling":
  - `VERIFY_DOPA` inputs are used for the DOPA call, then discarded. Only `result`, `citizenIdMasked` and `checkedAt` are kept.
  - Bodies of create and `/actions` are not logged, and problem details name fields, never values.
  - The idempotency store keeps the fingerprint and the response, never the raw request.
- The six personal-data fields (`accountNumber`, `citizenId`, `laserCode`, `firstNameTh`, `lastNameTh`, `dateOfBirth`) are marked `x-pii: true` and `writeOnly: true`, so generated clients and docs treat them as input-only.
- New header component `CacheControl` (`no-store`) on every 2xx response that carries application data: create 201, GET 200 and actions 200.

**Why:** the spec masked outputs but said nothing about storage, logs, caches or the idempotency store. Those are where personal data usually leaks: a replay cache or an access log holding citizen IDs and laser codes. Each rule is now stated and, where it can be checked from the spec, enforced by the validator.

**Sources:**
- `no-store`: RFC 9111 §5.2.2.5 (https://www.rfc-editor.org/rfc/rfc9111.html#section-5.2.2.5) [Official, from prior knowledge; not fetched this iteration]
- `writeOnly`: JSON Schema 2020-12 Validation §9.4 (https://json-schema.org/draft/2020-12/json-schema-validation#section-9.4) [Official, from prior knowledge; not fetched this iteration]
- Data minimisation as a PDPA duty: [Unverified]; Thai statute text was not reachable (see the spec's regulatory points).

**Validation:** 145 checks pass (was 126). New checks:
- every `x-pii` field is `writeOnly` (6 fields)
- no response example contains a PII value used in a request example
- every 2xx JSON response sends `Cache-Control`

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 4 |
| Consistency and naming | 4 |
| Security and PII minimisation | 4 (retention periods and field-level encryption at rest not specified; need the bank's policy) |
| Resilience | 3 |
| Regulatory traceability and evidence | 4 |
| Evolvability | 3 |
| Examples and testability | 4 |

### Iteration 4 (spec v0.6.0): resilience 3 → 4

**Changed:**
- New `info.description` section "Retries and external checks":
  - **Time budget:** risk engine 3 s, DOPA 5 s, server answers within 8 s, clients wait at least 10 s.
  - **503 behaviour:** a 503 comes with `Retry-After`, changes nothing and does not count a DOPA attempt. It comes at once when the circuit breaker is open.
  - **503 is not stored under the `Idempotency-Key`.** Only final outcomes are stored, so a retry with the same key runs the action again instead of replaying the 503 forever.
  - **Lost response:** repeat the request with the same key. It is replayed if it finished, gets 409 if still running, or runs if it never started.
  - **Client retry policy:** at most 3 retries, `Retry-After` or exponential backoff with jitter.
  - **Why repeating is safe:** both external checks have no external side effect.
- `DependencyUnavailable` (503) states the rules above, documents `Retry-After` as delay-seconds and sends `Cache-Control: no-store`.
- Assumption updated: if DOPA is often slower than 5 s, move `VERIFY_DOPA` to 202 Accepted with a `VERIFYING_DOPA` status.

**Why:** the spec said "retry with the same `Idempotency-Key`" after a 503 but never said whether the 503 was stored under that key. If it is, every retry replays the 503 and the customer is stuck. It also gave no timeout budget and did not say whether a failed DOPA call uses up one of the 3 attempts. Both gaps could leave an application stuck, or reject a customer because of an outage.

**Sources:**
- `Retry-After` with 503, delay-seconds form: RFC 9110 §10.2.3 [Official, read in the validation pass]
- Which responses an idempotency store keeps: the Idempotency-Key draft-09 leaves this to the resource. Storing only final outcomes is a design choice [Inference].
- 3 s / 5 s / 8 s budgets: placeholders to tune from DOPA and risk-engine SLAs [Assumption].

**Validation:** 151 checks pass (was 145). New checks: actions 503 has `Retry-After`; 503 states it is not stored; the four retry rules are present in the description.

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 4 |
| Consistency and naming | 4 |
| Security and PII minimisation | 4 |
| Resilience | 4 (timeouts are placeholders; the async 202 path is described but not specified) |
| Regulatory traceability and evidence | 4 |
| Evolvability | 3 |
| Examples and testability | 4 |

### Iteration 5 (spec v0.7.0): evolvability 3 → 4

**Changed:**
- New `info.description` section "Compatibility and versioning":
  - **Additive changes inside `/v1` that clients must survive:** new response fields, new enum values, new steps and actions, and new problem types. For each one it says what a client should do (unknown status → follow `allowedActions`; unknown action → skip it).
  - **Breaking changes go to `/v2`.** It lists what counts as breaking. `/v1` stays at least 12 months after `/v2` ships, with `Deprecation` (RFC 9745), `Sunset` (RFC 8594) and `Link rel="deprecation"`.
  - **Document versioning:** semantic versioning of `info.version`.
- Every enum a client reads in a response (7 of them) is marked `x-extensible-enum: true`. HTTP `method` stays closed.
- `progress.totalSteps` is no longer `const: 5` and `completedSteps` has no maximum of 5. Adding a step is now an additive change, not a breaking one.

**Why:** closed enums in responses are the most common way an additive change breaks generated clients. A Java client using Jackson fails to deserialise a status it has never seen. The `const: 5` from iteration 2 would also have made a sixth step a breaking change. The spec now says what may change and how clients must cope.

**Sources:**
- `Deprecation` header: RFC 9745 (https://www.rfc-editor.org/rfc/rfc9745.html); `Sunset` header: RFC 8594 (https://www.rfc-editor.org/rfc/rfc8594.html) [Official, from prior knowledge; not fetched this iteration]
- Clients must ignore unknown problem members: RFC 9457 §3.2 [Official, read in the validation pass]
- `x-extensible-enum`: a vendor extension popularised by the Zalando RESTful API Guidelines, not an OpenAPI standard [Reliable convention, from prior knowledge]
- 12-month sunset window: [Assumption]; set by the bank's API governance.

**Validation:** 160 checks pass (was 151). New checks:
- every response enum except `method` is `x-extensible-enum`
- `totalSteps` can grow
- the compatibility policy is present

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 4 |
| Consistency and naming | 4 |
| Security and PII minimisation | 4 |
| Resilience | 4 |
| Regulatory traceability and evidence | 4 |
| Evolvability | 4 (no worked example of a deprecation response; `x-extensible-enum` is not understood by every generator) |
| Examples and testability | 4 |

### Iteration 6 (spec v0.8.0): consistency and naming 4 → 5

**Changed:**
- **Unified document field names.** Both document steps now use the same three names in the request and in the step result: `documentId`, `documentVersion`, `documentDigest`.
  - Market conduct's `disclosureId`/`disclosureVersion` are renamed.
  - PDPA's `consentVersion` is renamed, and PDPA gains the `documentId` it lacked.
  - These are the same values as `allowedActions[].document` (`id`, `version`, `sha256`), now built from shared schemas `DocumentId` and `DocumentVersion`.
- **New section "Naming conventions":** a table of patterns for actions, statuses, step results, fields (`…At`, `…Masked`, `…Code`), document fields and problem types, plus the full action → status → step result mapping.

**Why:** the two document steps described the same idea with three different names (`disclosureId`, `disclosureVersion`, `consentVersion`), and PDPA had no document id at all. A client copying `allowedActions[].document` into `data` needed a different mapping per step. Now it is one rule. Renaming is allowed because the spec is still 0.x (semantic versioning: anything may change before 1.0.0).

**Sources:**
- Semantic versioning, major version zero: https://semver.org/#spec-item-4 [Reliable, from prior knowledge; not fetched this iteration]
- Naming patterns: [Inference]; house conventions, no external standard.

**Validation:** 187 checks pass (was 160). New and updated checks:
- negative cases use the new names, and the old name `consentVersion` is rejected
- both document requests and results use the three shared names
- every action maps to an existing status and step result
- problem types are kebab-case
- every `date-time` field ends with `At`

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 4 |
| Consistency and naming | 5 |
| Security and PII minimisation | 4 |
| Resilience | 4 |
| Regulatory traceability and evidence | 4 |
| Evolvability | 4 |
| Examples and testability | 4 |

### Iteration 7 (spec v0.9.0): examples and testability 4 → 5

**Changed:**
- New file `specs/debit-card-application.arazzo.yaml` (Arazzo 1.0.1) with two runnable workflows:
  - **`applyHappyPath`:** create → all five steps → `CONFIRMED`. Each step chains `ETag` → `If-Match` and sends a unique quoted `Idempotency-Key` built from `runId`. Document values come from `allowedActions[0].document` of the previous response, not hard-coded. The run ends with `completedSteps == totalSteps`.
  - **`guardRails`:** same key replayed (expects `Idempotent-Replayed: true`), stale `ETag` → 412, skipped step → 409 `action-not-allowed`, then `CANCEL` → `CANCELLED`.
- New spec section "Executable flows", and an Arazzo row in the standards table.
- **Validator cross-checks the flows against the spec:**
  - operationIds exist and required parameters are sent
  - every `Idempotency-Key` is quoted
  - expected status codes are documented
  - each payload has exactly the action's required fields
  - expected statuses follow the action → status mapping
  - the happy path covers every step in order

**Why:** examples showed each response on its own, but nothing showed or checked the flow as a sequence: ETag chaining, carrying document values forward, or the guard-rail behaviours. Arazzo is the OpenAPI Initiative's standard for multi-step API workflows, so a runner can execute these against a test environment, and the validator keeps them in sync with the spec.

**Found while doing it:** the first draft of the flow sent `CONFIRM` with empty `data`. The new payload check caught it because `termsAccepted: true` is required. That is the kind of drift a hand-written test script would miss.

**Sources:**
- Arazzo Specification 1.0.1, OpenAPI Initiative (https://spec.openapis.org/arazzo/v1.0.1.html) [Official, from prior knowledge; not fetched this iteration]
- The flows are checked statically only; they have not been run against a server [Open].

**Validation:** 266 checks pass (was 187).

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 4 |
| Consistency and naming | 5 |
| Security and PII minimisation | 4 |
| Resilience | 4 |
| Regulatory traceability and evidence | 4 |
| Evolvability | 4 |
| Examples and testability | 5 |

### Iteration 8 (spec v0.10.0): regulatory traceability 4 → 5

**Changed:**
- **`AcceptanceEvidence` → `StepEvidence` (`channel`, `actor`, `requestId`), now required on every step result**, not only the two acceptances: risk check, market conduct, PDPA consent, DOPA and confirmation. `requestId` is the `Idempotency-Key` of the request that produced the result, which the access logs also keep (iteration 3), so a result links to its HTTP call.
- **Each step result keeps its own `…At` time.** Acceptance time moved out of the evidence object to `marketConduct.acceptedAt` and `pdpaConsent.acceptedAt`, matching `checkedAt` and `confirmedAt`.
- **`riskCheck.ruleSetVersion`** (required) records which risk rules or model produced the level, so a rejection can be explained later.
- **`dopa.referenceId`** (optional) holds DOPA's transaction reference. Whether DOPA returns one is [Unverified] and is added to the regulatory points.

**Why:** iteration 1 made acceptances provable, but the risk decision, the DOPA check and the final confirmation had only a timestamp. They did not record who triggered them, through which channel, which call, or which risk rules decided. Those are the records most likely to be asked for in a complaint or an audit ("why was I rejected?"). Every step now answers who, what, when, where, through which request and, for the risk check, under which rules.

**Sources:**
- Need to explain risk-based decisions and keep CDD records: AML/CDD ministerial regulation [Unverified]; text not reachable (see the spec's regulatory points).
- The record design itself: [Inference].

**Validation:** 296 checks pass (was 266). New checks:
- every step result requires `evidence` and its own `…At`
- `StepEvidence` holds exactly `channel`, `actor` and `requestId`
- the risk result requires `ruleSetVersion`
- every step in every response example carries `evidence.requestId`

**Note on the score:** 5 means the spec now records everything the rubric asks for. Whether that meets Thai law still depends on the compliance review listed in the spec.

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 4 |
| Consistency and naming | 5 |
| Security and PII minimisation | 4 |
| Resilience | 4 |
| Regulatory traceability and evidence | 5 |
| Evolvability | 4 |
| Examples and testability | 5 |

### Iteration 9 (spec v0.11.0): resilience 4 → 5

**Changed:**
- **New final status `EXPIRED`, set by the server.** It is added to the flow table as "Expire (server, no action)".
- **`expiresAt` on every non-final application:** 30 days after `createdAt`. It is fixed and does not move when a step completes.
- **Rule added to "Retries and external checks":** at `expiresAt` the server moves the application to `EXPIRED`, which is final and offers no actions. In Camunda this is a timer boundary event on the waiting task. An action after expiry gets 409 `action-not-allowed` with `currentStatus: EXPIRED`.
- **New example `ExpiredApplication`** (abandoned after step 2) on `GET`. The five open examples now carry `expiresAt`.
- **New assumption:** 30 days is a placeholder for the product owner.

**Why:** the rubric's 5 for resilience includes "no stuck states". An application that a customer abandoned halfway stayed open forever, with an old risk result and old document acceptances still counting, and the Camunda process instance waiting forever. A fixed expiry closes every path. Because the date does not move, a stale risk check cannot be kept alive by completing a later step.

**Sources:**
- Timer boundary events: Camunda 8 / BPMN 2.0 (https://docs.camunda.io/docs/components/modeler/bpmn/timer-events/) [Official, from prior knowledge; not fetched this iteration]
- Adding `EXPIRED` is additive because `ApplicationStatus` is `x-extensible-enum` (iteration 5).

**Validation:** 324 checks pass (was 296). New checks:
- final statuses include `EXPIRED`
- every final example offers no actions and has no `expiresAt`
- every open example has `expiresAt` later than `updatedAt` and offers `CANCEL`
- the expiry rule is stated

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 4 |
| Consistency and naming | 5 |
| Security and PII minimisation | 4 |
| Resilience | 5 (timeouts and the 30-day expiry are placeholders to tune, not design gaps) |
| Regulatory traceability and evidence | 5 |
| Evolvability | 4 |
| Examples and testability | 5 |

### Iteration 10 (spec v0.12.0): client ergonomics 4 → 5

**Changed:**
- **New operation `GET /documents/{documentId}/{documentVersion}`** (`getCustomerDocument`, tag "Customer documents"). It is the target of `allowedActions[].document.href`, which iteration 2 left pointing at a service this spec did not define.
- **The `200` returns the document as `text/html`.** Its headers:
  - **`Repr-Digest: sha-256=:…:`** (RFC 9530): the client can check the bytes against `document.sha256` before display.
  - **Strong `ETag`.**
  - **`Cache-Control: public, max-age=31536000, immutable`** (RFC 8246): a document version never changes and holds no personal data, unlike application responses, which stay `no-store`.
- `DocumentRef.href` now names this operation, and the standards table gains RFC 9530 and RFC 8246.

**Why:** a client could learn which document to show (iteration 2) but not how to fetch it from this API, so it had to know a second, unspecified service. Now one spec covers the whole journey. The digest header lets a client detect a wrong or stale copy before the customer accepts it, instead of finding out from a 400 afterwards.

**Sources:**
- `Repr-Digest`: RFC 9530 Digest Fields (https://www.rfc-editor.org/rfc/rfc9530.html) [Official, from prior knowledge; not fetched this iteration]
- `immutable`: RFC 8246 (https://www.rfc-editor.org/rfc/rfc8246.html) [Official, from prior knowledge; not fetched this iteration]
- `max-age`: RFC 9111 §5.2.2.1 [Official, from prior knowledge]

**Validation:** 332 checks pass (was 324). New checks:
- the document endpoint exists and returns `Repr-Digest`
- the `Repr-Digest` example is the base64 form of the hex digest in `ETag` (computed, not copied)
- every advertised document `href` matches the endpoint path

The HTML renders 4 operations with no horizontal overflow.

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 5 |
| Consistency and naming | 5 |
| Security and PII minimisation | 4 |
| Resilience | 5 |
| Regulatory traceability and evidence | 5 |
| Evolvability | 4 |
| Examples and testability | 5 |

### Iteration 11 (spec v0.13.0): evolvability 4 → 5

**Changed:**
- **New header components `Deprecation` (RFC 9745 Structured Field Date), `Sunset` (RFC 8594 HTTP-date) and `DeprecationLink` (`rel="deprecation"`).** They are declared on all four 2xx responses (create, read, actions, document) and are present only once `/v1` is deprecated. Generated clients can now read them, rather than the policy living only in prose.
- **Worked example in "Compatibility and versioning":** the exact three headers a client would see (`Deprecation: @1814400000`, `Sunset: Sat, 01 Jul 2028 00:00:00 GMT`, the link), and advice to alert on the first `Deprecation` seen.
- **Concrete generator settings for unknown enum values:** openapi-generator `enumUnknownDefaultCase=true`, or Jackson `READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE` with `@JsonEnumDefaultValue`. This covers generators that ignore `x-extensible-enum`.
- **The HTML generator now renders fenced code blocks** in descriptions.

**Why:** both gaps noted at iteration 5 are closed. The deprecation policy had no machine-readable form or worked example. The `x-extensible-enum` hint is ignored by most generators, so the spec now names the switch that actually makes them tolerate new values.

**Sources:**
- RFC 9745 The Deprecation HTTP Response Header Field (https://www.rfc-editor.org/rfc/rfc9745.html) [Official, from prior knowledge; not fetched this iteration]
- RFC 8594 The Sunset HTTP Header Field (https://www.rfc-editor.org/rfc/rfc8594.html) [Official, from prior knowledge]
- openapi-generator `enumUnknownDefaultCase` option (https://openapi-generator.tech/docs/generators/java/) [Reliable, from prior knowledge]
- Jackson `DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE` and `@JsonEnumDefaultValue` [Reliable, from prior knowledge]

**Validation:** 347 checks pass (was 332). New checks:
- every 2xx response declares the three headers
- `Deprecation` example is a Structured Field Date
- `Sunset` is at least 12 months after `Deprecation`, computed from the examples
- the policy text shows the same values
- the generator setting is documented

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 5 |
| Consistency and naming | 5 |
| Security and PII minimisation | 4 |
| Resilience | 5 |
| Regulatory traceability and evidence | 5 |
| Evolvability | 5 |
| Examples and testability | 5 |

### Iteration 12 (spec v0.14.0): security and PII minimisation 4 → 5

**Changed:**
- **Step-up authentication** (RFC 9470) for the two sensitive actions: `VERIFY_DOPA` sends ID card data, and `CONFIRM` commits the application.
  - **Token requirement:** a multi-factor login (`acr` = `urn:bank:acr:mfa`) within the last 300 s (`auth_time`).
  - **Otherwise:** 401 `step-up-required` with `WWW-Authenticate: Bearer error="insufficient_user_authentication", acr_values="urn:bank:acr:mfa", max_age=300`.
  - **Retry:** the client re-authenticates and resends with the same `Idempotency-Key`. Nothing was stored, because step-up is checked before idempotency.
- **`allowedActions[].stepUp`** (new schema `StepUp`: `acrValues`, `maxAge`) tells the client in advance, so it can step up before the call instead of after a 401.
- **Updated around it:**
  - the check order (step-up comes after the action is known, before role)
  - the `bearerAuth` description (reads `acr` and `auth_time`)
  - the `WWW-Authenticate` header
  - the `Unauthorized` response, with a second example
  - the standards table
  - the Arazzo flows note (the runner needs an MFA token)

**Why:** a stolen or long-lived session token could complete the application and send ID card data without the customer present. Step-up binds the two actions that matter to a fresh, strong login. RFC 9470 gives a standard challenge that OAuth clients and identity providers already understand.

**Sources:**
- RFC 9470 OAuth 2.0 Step Up Authentication Challenge Protocol (https://www.rfc-editor.org/rfc/rfc9470.html) [Official, from prior knowledge; not fetched this iteration]
- `acr` and `auth_time` claims: OpenID Connect Core 1.0 §2 (https://openid.net/specs/openid-connect-core-1_0.html) [Official, from prior knowledge]
- Whether Thai regulation requires MFA for this transaction: [Unverified]. `urn:bank:acr:mfa` and 300 s are placeholders for the bank's identity provider.

**Validation:** 366 checks pass (was 347). New checks:
- in every example, exactly the sensitive actions carry a `stepUp` hint
- 401 documents `step-up-required`
- `WWW-Authenticate` documents the RFC 9470 challenge
- the check order includes step-up

**Note on the score:** retention periods and encryption at rest are still the bank's policy values, like the timeouts in resilience. The spec states where each applies but not the numbers.

| Criterion | Score |
|---|---|
| Standards conformance | 4 |
| Client ergonomics | 5 |
| Consistency and naming | 5 |
| Security and PII minimisation | 5 |
| Resilience | 5 |
| Regulatory traceability and evidence | 5 |
| Evolvability | 5 |
| Examples and testability | 5 |

### Iteration 13 (spec v0.15.0): standards conformance 4 → 5

**Changed:**
- **New "Problem types" catalog** in `info.description`, covering all 14 error `type`s. Each row gives type, status, title, when it happens and what the client does. This is the definition RFC 9457 §4 asks for and the content each type URI must resolve to.
- **Spec text states the URI rules:** type URIs are absolute (RFC 9457 §3.1.1 RECOMMENDED) and must resolve to HTML documentation (§4 SHOULD). The host `api.example.com` is marked as a placeholder to publish before go-live.
- **All citations added from prior knowledge in iterations 3–12 were checked against the RFC texts on rfc-editor.org,** and every section number held:
  - RFC 9470 §3
  - RFC 9530 §3
  - RFC 9745 §2 and §3 (published March 2025)
  - RFC 8594 §3
  - RFC 8246 §2
  - RFC 9111 §5.2.2.1/.5/.9
  - RFC 9457 §3.1.1, §4 and §4.2
- **The HTML renders the catalog** (14 rows, no overflow).

**Why:** the criterion's 5 is "every HTTP, error and idempotency rule traced to an RFC or draft section". Two things kept it at 4. The error types had no definition a type URI could resolve to. Half of the newer citations had never been checked against the source text. Both are now done.

**Sources (all fetched this iteration):**
- RFC 9457 https://www.rfc-editor.org/rfc/rfc9457.html [Official]
- RFC 9470 https://www.rfc-editor.org/rfc/rfc9470.html [Official]
- RFC 9530 https://www.rfc-editor.org/rfc/rfc9530.html [Official]
- RFC 9745 https://www.rfc-editor.org/rfc/rfc9745.html [Official]
- RFC 8594 https://www.rfc-editor.org/rfc/rfc8594.html [Official; Informational]
- RFC 8246 https://www.rfc-editor.org/rfc/rfc8246.html [Official]
- RFC 9111 https://www.rfc-editor.org/rfc/rfc9111.html [Official]

**Validation:** 395 checks pass (was 366). New checks:
- every problem type used anywhere in the spec is in the catalog, with the same status
- the catalog lists no unused type

**Still outside the spec:** the Idempotency-Key header is an Internet-Draft (draft-09), not an RFC. The spec follows it and says so.

| Criterion | Score |
|---|---|
| Standards conformance | 5 |
| Client ergonomics | 5 |
| Consistency and naming | 5 |
| Security and PII minimisation | 5 |
| Resilience | 5 |
| Regulatory traceability and evidence | 5 |
| Evolvability | 5 |
| Examples and testability | 5 |

## Final summary

The loop stopped after 13 iterations because every criterion reached 5. The total went from 26/40 to 40/40, and the spec from v0.2.0 to v0.15.0. Each iteration changed one thing and was checked by `validate_spec.py`, which grew from 107 to 395 checks, including cross-checks of the Arazzo flows against the spec.

**What the design gained:**
- **Traceability:** document digests and server-recorded evidence (`channel`, `actor`, `requestId`) on every step, and the risk rule set version.
- **Client guidance:** `allowedActions` names the document to show, whether step-up is needed, and the progress. A document endpoint with `Repr-Digest` and immutable caching.
- **Personal data:** six fields marked `writeOnly` and `x-pii`, no-log and no-cache rules, `Cache-Control: no-store`, and RFC 9470 step-up for `VERIFY_DOPA` and `CONFIRM`.
- **Resilience:** time budgets; 503 never stored under the idempotency key and never counting a DOPA attempt; client retry policy; `EXPIRED` so no application is left halfway.
- **Change over time:** a compatibility policy, extensible response enums with generator settings, and `Deprecation`/`Sunset`/`Link` headers on every 2xx.
- **Naming:** one naming scheme with the same document field names everywhere.
- **Errors:** a 14-entry problem type catalog.
- **Runnable flows:** `applyHappyPath` and `guardRails` in Arazzo 1.0.1.

**What 5/5 does not mean.** The scores are this loop's own judgement against its rubric, not an external audit. Before production:
- **Compliance must confirm the Thai regulatory points** listed in the spec: PDPA lawful basis, AML handling of `HIGH` risk, BoT market conduct evidence, and DOPA formats and reference. None of the official texts could be retrieved.
- **Replace the placeholder values:** timeouts, 30-day expiry, MFA `acr` and 300 s, retention, and the problem docs host `api.example.com`.
- **Run the Arazzo flows against a real server.** They are only checked statically.
- **Track the Idempotency-Key draft** until it becomes an RFC.

Files: `specs/debit-card-application.openapi.yaml`, `specs/debit-card-application.arazzo.yaml`, `specs/debit-card-application.html`, `specs/validate_spec.py`, `specs/design-loop/STATE.md`, `specs/design-loop/summary.html`. Nothing committed or pushed.
