# Payload validation, idempotency, optimistic locking and concurrency control for a multi-step workflow REST API (start → submit step N → confirm), Spring Boot 4 / Spring Framework 7

Scope: making the API calls safe to retry, safe under concurrent use, and validating each step's payload. Camunda engine internals are out of scope (another researcher covers them).
Labels: **[Official/Spec]** = IETF RFC/draft or official framework docs. **[Vendor example]** = a company's published API guidelines or product docs (Stripe, Google AIP, Zalando, Microsoft/Azure). **[Blog/opinion]** = third-party commentary. No blog sources were needed or used, so every finding below is Spec or Vendor.
Research date: 2026-12-15.

---

## 1. Idempotency: Idempotency-Key draft, Stripe, Zalando, Google AIP-155, Azure, and how to apply them to start / step submit / confirm

### Takeaway
The IETF Idempotency-Key header is still an Internet-Draft: **draft-ietf-httpapi-idempotency-key-header-09 (21 Nov 2026)**, Standards Track, IESG state "I-D Exists". It is not an RFC. Its error mapping is the de facto standard: **400** when the key is missing, **422** when the key is reused with a different payload, and **409** when the original request is still in flight. Key lifetime is left to the server. Vendors converge on about 24 hours (Stripe, Zalando). For "start process", the vendors recommend a permanent **business/secondary key with a uniqueness constraint** over relying only on a short-lived idempotency-key cache.

### Cited Findings

**IETF draft (status and normative text)**
- [Official/Spec] The latest revision is draft-ietf-httpapi-idempotency-key-header-**09**, published 21 Nov 2026 and expiring 25 May 2027. It is an active httpapi WG document, intended status Standards Track, IESG state "I-D Exists", with no responsible AD or shepherd listed. It is **not an RFC**. — [Datatracker](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/)
- [Official/Spec] The authors are J. Jena, S. Dalal and D. Tishkin. The -09 changelog (Appendix A) clarifies how resources define key uniqueness, relaxes "document idempotency behavior" from MUST to SHOULD, and clarifies optional fingerprints and duplicate handling. — [draft-09 HTML](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html)
- [Official/Spec] §2.1: the header is an RFC 9651 Structured Field Item, and its value "MUST be a String" (for example `Idempotency-Key: "8e03978e-40d5-43e8-bc93-6894a57f9324"`). — [Datatracker](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/)
- [Official/Spec] §2.2: "The idempotency key MUST be unique and MUST NOT be reused with another request with a different request payload." Unless the resource defines otherwise, keys match only on exact value. UUIDs are recommended. — [draft-09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html)
- [Official/Spec] §2.3: the resource MAY use time-based keys and purge them on expiry, and SHOULD publish its expiration policy. **The draft sets no duration.** — [draft-09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html)
- [Official/Spec] §2.4: a request **fingerprint** (for example a hash of the payload) is OPTIONAL. A matching fingerprint marks the request as a duplicate. A mismatch fails the request, and the original result is not returned. "A resource that does not use fingerprints cannot detect a key reused with a different payload." — [draft-09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html)
- [Official/Spec] §2.6 enforcement:
  - First request: process it normally.
  - Retry after completion: respond "consistently with the request having completed" according to the user's intent. A byte-identical replay is *not* mandated.
  - Concurrent retry: "SHOULD respond with a resource conflict error".
  - Source: [draft-09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html)
- [Official/Spec] §2.7 error handling:
  - **400** when the key is missing on an operation that requires it. The example problem+json title is "Idempotency-Key is missing", with a link to docs.
  - **422** when the key is reused with a different payload ("Idempotency-Key is already used"). The draft cites RFC 9110 §15.5.21.
  - **409** when the original is still being processed ("A request is outstanding for this Idempotency-Key").
  - Clients MUST correct the request before retrying, except after 409.
  - Source: [draft-09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html)
- [Official/Spec] Scope: the draft names POST and PATCH as the non-idempotent methods motivating the header (RFC 9110). It does not restrict the header to those methods. — [draft-09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html)

**Stripe**
- [Vendor example] Keys are client-generated, up to **255 chars**. V4 UUIDs are suggested. Do not put sensitive data (such as emails) in keys. — [Stripe idempotent requests](https://docs.stripe.com/api/idempotent_requests)
- [Vendor example] API v1 saves the **status code and body** of the first request "after endpoint execution begins". Retries return the saved response, **including 500 errors**. — [Stripe](https://docs.stripe.com/api/idempotent_requests)
- [Vendor example] API v1 removes keys after they are at least **24 hours** old. A reused key after that is treated as a new request. Stripe compares incoming parameters with the original and **errors if they differ**. — [Stripe](https://docs.stripe.com/api/idempotent_requests)
- [Vendor example] Results are **not saved** when parameters fail validation or the request conflicts with a concurrently executing request with the same key. Those requests can be retried. — [Stripe](https://docs.stripe.com/api/idempotent_requests)
- [Vendor example] All v1 POSTs accept keys. Sending keys on GET/DELETE "has no effect". — [Stripe](https://docs.stripe.com/api/idempotent_requests)
- [Vendor example] API v2 differs: retries do not repeat successful operations. Stripe drives failed or partial work to completion and returns an *updated* response, rather than replaying a stored one. — [Stripe](https://docs.stripe.com/api/idempotent_requests)

**Zalando RESTful API Guidelines**
- [Vendor example] **#229 SHOULD** design POST and PATCH idempotent. Three patterns are offered: a conditional key (`If-Match`), a secondary key in the body, and an `Idempotency-Key` header. — [Zalando guidelines](https://opensource.zalando.com/restful-api-guidelines/#229)
- [Vendor example] **#230 MAY** support `Idempotency-Key`:
  - The key is stored "temporarily, e.g. for 24 hours, together with the response and the request hash".
  - "The key cache is not intended as request log, and therefore should have a limited lifetime".
  - The guideline warns that the resource and the key cache need **transactional** updates, which is hard to get right in distributed systems.
  - Source: [Zalando #230](https://opensource.zalando.com/restful-api-guidelines/#230)
- [Vendor example] **#231 SHOULD** use a **secondary key** for idempotent POST. The key is "stored permanently in the resource as alternate key or combined key" with a uniqueness constraint (example: a shopping-cart id in an order). A retry that hits the existing secondary key should return **409**. Return 200 only if the returned resource is the original one. — [Zalando #231](https://opensource.zalando.com/restful-api-guidelines/#231)

**Google AIP-155 (request identification)**
- [Vendor example] Add an optional `string request_id` to the request message. It should accept UUIDs, and APIs may restrict it to UUID4 using the `(google.api.field_info).format = UUID4` annotation. — [AIP-155](https://google.aip.dev/155)
- [Vendor example] "Providing a request ID **must** guarantee idempotency." On a duplicate, return the response of the earlier successful request. If an identical response is impossible (the resource was updated since), the method MAY return the current resource state. — [AIP-155](https://google.aip.dev/155)
- [Vendor example] Retention: "APIs may choose any reasonable timeframe". AIP-155 **does not say** what to do when the same request_id arrives with a different payload. — [AIP-155](https://google.aip.dev/155)

**Microsoft Azure REST guidelines**
- [Vendor example] POST operations SHOULD support **OASIS Repeatable Requests v1.0** (`Repeatability-Request-ID`, `Repeatability-First-Sent`, `Repeatability-Result`):
  - The tracking window MUST be at least **5 minutes**.
  - Return **501** if repeatability headers are sent to an operation that doesn't support them.
  - POST-create must be idempotent and return 201 with the new URL.
  - Source: [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)
- [Vendor example] For LRO `Operation-Id`: fail with **409** if the id matches an existing operation, *unless* the request is identical (a retry). — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)

### Inferences
- **Status-code conflict for "same key, different payload":** the IETF draft says **422**. Stripe "errors" (it does not specify the code on the fetched page). Zalando's status-code table says *do not use 422* and use 400 instead (see §4). Google is silent. A spec-aligned choice is **422 for key misuse**, documented as an exception to any house rule.
- **Start process:** combine the two layers.
  - Layer 1: a permanent business key (for example `applicationNo` / `businessKey`) with a DB unique constraint, per Zalando #231. This prevents double instances even after the idempotency cache expires.
  - Layer 2: an `Idempotency-Key` with a short TTL (about 24 h) that replays the original `201 Created` + `Location` + body to network retries.
  - When the business key already exists and the idempotency key is new or absent: return **409** with a problem+json that links to the existing instance (Zalando #231). Alternatively return 200/201 with the *same* instance only if your contract says so.
- **Step submit / confirm:** these are state transitions on an existing aggregate. Idempotency can come from:
  - (a) an `Idempotency-Key` per step call, or
  - (b) the state machine itself. "Step 2 already completed with an identical payload" returns the stored result. Under RFC 9110 §13.1.1 an origin server may answer **2xx** when it can tell the requested change already succeeded (see §2).
  - Combine (b) with `If-Match` for concurrency.
- **Storage pattern** (derived from the draft and Zalando):
  - Key table: (client/tenant id, idempotency key) → request fingerprint (hash of the canonicalized body + method + path), status (IN_PROGRESS / COMPLETED), response status, headers, body, and expires_at.
  - Insert the IN_PROGRESS row with a unique constraint *before* doing work. A concurrent duplicate then hits the constraint and gets **409**.
  - Write the result in the same DB transaction as the business change where possible (Zalando's "transactional" warning).
  - Following Stripe, do not persist results of requests rejected by validation before execution, so the client can fix the request and retry with the same key.
- Scope keys per client/user (the draft allows the resource to define uniqueness) so one tenant cannot replay another tenant's response.

### Gaps
- Stripe's exact HTTP status for "parameters differ from original" isn't stated on the fetched page. It is commonly reported as 400 `idempotency_error`, but that was not verified here.
- The draft is not yet an RFC. No IESG review, AD or shepherd is listed, so the status codes could still change before publication.

---

## 2. Optimistic locking: ETag, If-Match, 412, 428, weak vs strong, AIP-154, Zalando, Microsoft; computing the version of a process aggregate

### Takeaway
Use a **strong ETag derived from the aggregate's version** and require it on every state-changing call with `If-Match`:
- Mismatch → **412 Precondition Failed** (RFC 9110).
- Header missing where required → **428 Precondition Required** (RFC 6585).
- `If-Match` requires **strong** comparison, so weak ETags (`W/"..."`) never match for writes.

Google is the outlier: it maps etag mismatch to `ABORTED` (HTTP 409), not 412.

### Cited Findings

**RFC 9110 / RFC 6585**
- [Official/Spec] RFC 9110 §13.1.1 If-Match:
  - "An origin server MUST use the strong comparison function when comparing entity tags for If-Match".
  - The server "MUST NOT perform the requested method if the condition evaluates to false".
  - Instead it may respond 412, or **2xx if the change requested has already succeeded**.
  - Source: [RFC 9110 §13.1.1](https://www.rfc-editor.org/rfc/rfc9110.html#name-if-match)
- [Official/Spec] RFC 9110 §13.2.2 precedence, step 1: when If-Match is present and false, "respond 412 (Precondition Failed) unless it can be determined that the state-changing request has already succeeded". — [RFC 9110 §13.2.2](https://www.rfc-editor.org/rfc/rfc9110.html#name-precedence-of-preconditions)
- [Official/Spec] RFC 9110 §15.5.13: 412 means "one or more conditions given in the request header fields evaluated to false when tested on the server." — [RFC 9110 §15.5.13](https://www.rfc-editor.org/rfc/rfc9110.html#name-412-precondition-failed)
- [Official/Spec] RFC 9110 §13.1.2 notes that weak entity tags can be used for cache validation "even if there have been changes to the representation data". This is why they are unsuitable for If-Match. — [RFC 9110 §13.1.2](https://www.rfc-editor.org/rfc/rfc9110.html#name-if-none-match)
- [Official/Spec] RFC 6585 §3: "The 428 status code indicates that the origin server requires the request to be conditional."
  - Typical use: avoiding the "lost update" problem.
  - Responses "SHOULD explain how to resubmit the request successfully" and "MUST NOT be stored by a cache".
  - §7.1: 428 is optional, and "clients cannot rely upon its use to prevent 'lost update' conflicts."
  - Source: [RFC 6585](https://www.rfc-editor.org/rfc/rfc6585.html#section-3)

**Google AIP-154**
- [Vendor example] The resource's `etag` field "must be a string, and must be named etag". It is output by the server and should follow RFC 7232. Values include quotes (`"foo"`). Weak etags must carry `W/`, and resources should document which type they use. — [AIP-154](https://google.aip.dev/154)
- [Vendor example] If the client omits the etag, the service "should permit the request". Services that need strong consistency may require it and reject requests without it with `INVALID_ARGUMENT`. — [AIP-154](https://google.aip.dev/154)
- [Vendor example] On mismatch the service "must send an **ABORTED** error response". This was changed from FAILED_PRECONDITION on 2021-03-05, and the changelog notes ABORTED maps to **HTTP 409**. — [AIP-154](https://google.aip.dev/154)
- [Vendor example] Where the etag goes:
  - Update: on the resource.
  - Delete and **custom methods**: as an `etag` field on the request message.
  - This is the relevant pattern for "submit step" / "confirm" action endpoints.
  - Source: [AIP-154](https://google.aip.dev/154)

**Zalando**
- [Vendor example] **#182 MAY** support `ETag` with `If-Match`/`If-None-Match`:
  - A failed `If-Match` → **412**.
  - `If-None-Match: *` on create exposes create conflicts, and a match → 412.
  - The ETag may be a body hash, a hash of last-modified, or a **version number**.
  - Source: [Zalando #182](https://opensource.zalando.com/restful-api-guidelines/#182)
- [Vendor example] Status table:
  - **412**: "Returned for conditional requests, e.g. If-Match if the condition failed", used for optimistic locking.
  - **428**: "Server requires the request to be conditional … 'lost update problem'".
  - **409**: failed `If-*` conditions should use 412, *not* 409.
  - **423 Locked**: indicates pessimistic locking, and "we recommend using optimistic locking instead."
  - Source: [Zalando guidelines, HTTP status codes](https://opensource.zalando.com/restful-api-guidelines/#http-status-codes-and-errors)

**Microsoft Azure**
- [Vendor example] DO honor precondition headers, and DO return the appropriate precondition-failed response. YOU SHOULD return `ETag` on any operation returning or updating the resource. ETags are "strongly preferred" over Last-Modified, which has 1-second resolution. — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)
- [Vendor example] PUT/PATCH/DELETE: `If-Match` mismatch → **412**, and `If-None-Match: *` when the resource exists → 412. GET with a matching `If-None-Match` → 304. — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)
- [Vendor example] Azure says YOU SHOULD use a **hash of the whole representation rather than a version number**. Its reasoning is that version-number ETags break client retries of conditional updates. Weak ETags MAY be used where hashing is expensive or cosmetic changes should be ignored. — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)

### Inferences
- **Vendors disagree on the ETag source.** Zalando and Google accept a version number. Azure prefers a content hash so a retried conditional update stays valid.
  - With a version number, a retried successful update (whose response was lost) gets 412.
  - The RFC 9110 §13.1.1 "2xx if already succeeded" clause, or an Idempotency-Key replay, fixes that.
  - Recommendation: **version-number ETag + Idempotency-Key on writes**.
- **Computing the ETag for a process aggregate:** keep a process/aggregate row in the service DB (process id, business key, current step, status, step data, `@Version long version`). Emit `ETag: "<processId>-<version>"`, which is strong and cheap.
  - Engine state alone (for example the current task id) is not a reliable monotonic version. It changes on engine-internal transitions the client doesn't see, and it doesn't change when the service's own step data changes.
  - The service-owned version column is therefore the safer basis.
  - Bump the version on every client-visible transition, including asynchronous completion of a step.
- Require `If-Match` on step submit and confirm (428 if missing). Optimistic locking is the only thing preventing two users from racing on the same step.
- If you follow Google, document 409 for etag mismatch. The HTTP-native choice (RFC 9110, Zalando, Azure) is 412.

### Gaps
- No vendor guide addresses ETags for workflow aggregates specifically. The guidance above is inferred from generic resource guidance.

---

## 3. Concurrency scenarios: which status code

### Takeaway
- Precondition (version) failure → **412**.
- Request incompatible with current *business state* (wrong step, already confirmed, step still processing) → **409**.
- Same idempotency key still in flight → **409** (IETF draft).
- Same key with a different payload → **422** (IETF draft).
- Semantically invalid payload → **422** (RFC 9110) or **400** (Zalando house rule).
- **425 Too Early is not appropriate.** It is defined for TLS early-data replay risk, not for "previous step still running".

### Cited Findings
- [Official/Spec] RFC 9110 §15.5.10, 409: "the request could not be completed due to a conflict with the current state of the target resource". The spec's example is versioned PUT changes that conflict with an earlier third-party request. — [RFC 9110 §15.5.10](https://www.rfc-editor.org/rfc/rfc9110.html#name-409-conflict)
- [Official/Spec] RFC 9110 §15.5.21, 422: used when the content is syntactically correct but semantically erroneous (the XML example: "well-formed … but semantically erroneous"). — [RFC 9110 §15.5.21](https://www.rfc-editor.org/rfc/rfc9110.html#name-422-unprocessable-content)
- [Official/Spec] RFC 9110 §15.5.1, 400: "the server cannot or will not process the request due to something that is perceived to be a client error". — [RFC 9110 §15.5.1](https://www.rfc-editor.org/rfc/rfc9110.html#name-400-bad-request)
- [Official/Spec] RFC 8470 defines **425 Too Early** for requests in TLS 1.3 early data that the server is unwilling to risk processing because they might be replayed. It is unrelated to application-level ordering. — [RFC 8470 §5.2](https://www.rfc-editor.org/rfc/rfc8470.html#section-5.2)
- [Official/Spec] IETF Idempotency-Key draft §2.7: retry while the original is outstanding → **409**. No correction is needed, so the client can retry later. — [draft-09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html)
- [Vendor example] Zalando: failed `If-*` conditions use 412, not 409. Zalando recommends optimistic over pessimistic locking (423). — [Zalando status codes](https://opensource.zalando.com/restful-api-guidelines/#http-status-codes-and-errors)
- [Vendor example] Stripe v1 does not save the result of a request that "conflicts with another request that's executing concurrently", and the client can retry it. — [Stripe](https://docs.stripe.com/api/idempotent_requests)

### Inferences (scenario → response)

| Scenario | Mechanism | Response |
|---|---|---|
| Two users submit step N on the same process, both with `If-Match: "p1-v5"` | DB `@Version` / conditional update. The first wins (→ v6). | First: 200/202 + `ETag: "p1-v6"`. Second: **412** (RFC 9110 §13.1.1). Client re-GETs and re-decides. |
| Client submits step 2 while step 1 is still processing asynchronously (state = STEP1_PROCESSING) | State-machine guard in the service | **409** + problem+json (`type: .../step-not-active`, `currentStep`, `status`) + optionally `Retry-After`. Not 425 (RFC 8470), and not 412 unless the client's ETag is stale. |
| Step submitted for a step already completed, identical payload (lost response) | Idempotency-Key replay, or a "same payload already applied" check | Replay the original 2xx (draft §2.6). RFC 9110 §13.2.2 also permits 2xx when the change already succeeded. |
| Same step, different payload, after completion | State guard | **409** (the step is closed). If the same Idempotency-Key is reused with a different body → **422**. |
| Double-click on confirm (two requests, same Idempotency-Key, near-simultaneous) | Unique-insert of the key row as IN_PROGRESS | First: 200/201/202. Second while in flight: **409** (draft §2.7). Second after completion: replay of the first response. |
| Double-click confirm with no Idempotency-Key but `If-Match` | Version check | The second gets **412**, or 2xx if the server detects "already confirmed" (RFC 9110 §13.2.2). |
| `If-Match` missing on a required write | Precondition required | **428** (RFC 6585) with problem+json explaining how to resubmit. |
| Start process with a business key that already has an active instance | Unique constraint | **409** with a link to the existing instance (Zalando #231). |

- For asynchronous steps, returning **202 Accepted** with `Location` pointing to a status resource or the process resource, plus the new ETag, lets clients poll instead of racing.

### Gaps
- No spec defines a status code specifically for "previous async step not finished". 409 is the closest fit to RFC 9110 semantics, but it is an inference.

---

## 4. Per-step payload validation and error format (RFC 9457 Problem Details)

### Takeaway
Validate in two layers, both at the API layer before calling the engine:
1. Syntactic/structural validation (schema and Bean Validation) → **400**, or 422 if you follow RFC 9110 semantics.
2. Business/state validation against the current process state → **409** for state conflicts, **422** for semantically invalid content.

Return all errors as **RFC 9457 `application/problem+json`**. RFC 9457 obsoletes RFC 7807. Use an `errors` extension array with JSON Pointers for field-level errors.

### Cited Findings
- [Official/Spec] **RFC 9457 obsoletes RFC 7807.** Changes include a registry of common problem type URIs (§4.2), clearer guidance on multiple problems (§3), and guidance on non-dereferenceable type URIs (§3.1.1). — [RFC 9457 Appendix D](https://www.rfc-editor.org/rfc/rfc9457.html#appendix-D)
- [Official/Spec] Members (§3.1):
  - `type`: a URI reference, and the primary identifier. If absent it is assumed to be `about:blank`, which means no semantics beyond the status code.
  - `status`: advisory, and must match the actual status code.
  - `title`: a short summary, stable across occurrences.
  - `detail`: explains this occurrence and helps the client fix it.
  - `instance`: a URI reference for this specific occurrence.
  - Source: [RFC 9457 §3.1](https://www.rfc-editor.org/rfc/rfc9457.html#section-3.1)
- [Official/Spec] §3's example is a **422** response with an `errors` extension array. Each item has `detail` and `pointer` (a JSON Pointer, RFC 6901, into the request body). This is the pattern for multi-field validation errors. — [RFC 9457 §3](https://www.rfc-editor.org/rfc/rfc9457.html#section-3)
- [Official/Spec] §3: when problems of *different* types occur, "it is RECOMMENDED that the most relevant or urgent problem be represented in the response". Multiple problems of the same type can be grouped in an extension such as `errors`. — [RFC 9457 §3](https://www.rfc-editor.org/rfc/rfc9457.html#section-3)
- [Official/Spec] Media types: `application/problem+json` and `application/problem+xml` (Appendix B). — [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html)
- [Vendor example] Zalando **#176 MUST** support problem JSON: "every endpoints must be capable of returning a Problem JSON on client usage errors". Clients must not rely on it, because infrastructure may produce non-problem errors. **#177 MUST NOT** expose stack traces. — [Zalando #176](https://opensource.zalando.com/restful-api-guidelines/#176)
- [Vendor example] Zalando's status table marks **422 as "do not use"**: "We do not recommend this code to be used as 400 already covers most use-cases". This conflicts with RFC 9457's own 422 example and with the IETF Idempotency-Key draft's use of 422. — [Zalando status codes](https://opensource.zalando.com/restful-api-guidelines/#http-status-codes-and-errors); contrasted with [RFC 9457 §3](https://www.rfc-editor.org/rfc/rfc9457.html#section-3)
- [Vendor example] Azure uses its own error shape, not problem+json: an `error` object with `code`, `message`, `target`, `details[]` and `innererror`, plus an `x-ms-error-code` header that must equal `error.code`. Error codes are part of the API contract. — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)

### Inferences
- **Where validation should live:** in the Spring API layer, per step, before the engine call. The client gets synchronous, field-addressable errors (JSON Pointer), and the engine only sees well-formed, state-valid commands.
  - Engine-side checks (for example gateway conditions) remain the last line of defense. Their failures should be translated to 409/422 problem+json rather than leaking engine exceptions (Zalando #177).
- Suggested problem `type` catalogue for this API:
  - `.../validation-error` (400 or 422, with `errors[]`)
  - `.../step-not-active` (409)
  - `.../process-already-exists` (409)
  - `.../precondition-failed` (412)
  - `.../precondition-required` (428)
  - `.../idempotency-key-reused` (422)
  - `.../request-in-progress` (409)
- Pick one convention for syntactic errors (400 per Zalando, or 422 per RFC 9110/9457) and document it. Use 422 for idempotency-key misuse regardless, to match the IETF draft.

### Gaps
- Using JSON Schema per step (versus Bean Validation) was not researched against an official source here. No authoritative guidance was found that recommends one over the other.

---

## 5. Spring specifics (Spring Framework 7 / Spring Boot 4)

### Takeaway
- Spring MVC renders RFC 9457 natively through `ProblemDetail` / `ErrorResponse` / `ResponseEntityExceptionHandler`.
- Built-in method validation (since 6.1) means you must handle both `MethodArgumentNotValidException` and `HandlerMethodValidationException`.
- `ShallowEtagHeaderFilter` only does `If-None-Match` → 304 and explicitly **does not** handle `If-Match`. Optimistic locking must be done in the controller or service using an entity `@Version` and `WebRequest.checkNotModified(etag)`, or an explicit compare that throws a 412 `ErrorResponseException`.

### Cited Findings
- [Official/Spec] `ShallowEtagHeaderFilter` computes an MD5 of the buffered response and compares it with `If-None-Match` → 304. It "saves network bandwidth but not CPU, as the full response must be computed for each request". It supports `writeWeakETag`. "State-changing HTTP methods and other HTTP conditional request headers such as `If-Match` and `If-Unmodified-Since` are outside the scope of this filter." For async requests it must be mapped with `DispatcherType.ASYNC`. (Spring Framework 7.1 docs.) — [Spring MVC Filters](https://docs.spring.io/spring-framework/reference/web/webmvc/filters.html)
- [Official/Spec] Spring recommends computing the ETag in the controller, via `ResponseEntity.ok().eTag(version)` or `WebRequest.checkNotModified(eTag)`. "For conditional `POST`, `PUT`, and `DELETE`, you can instead set the response to 412 (PRECONDITION_FAILED), to prevent concurrent modification." — [Spring MVC HTTP Caching](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-caching.html)
- [Official/Spec] Error responses:
  - `ProblemDetail` is the RFC 9457 container.
  - All Spring MVC exceptions implement `ErrorResponse`.
  - Extend `ErrorResponseException` for custom exceptions.
  - `ResponseEntityExceptionHandler` is a base `@ControllerAdvice` for all MVC exceptions.
  - Custom fields go into the `properties` map, which `ProblemDetailJacksonMixin` unwraps to top-level JSON, or into a `ProblemDetail` subclass.
  - Source: [Spring MVC Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)
- [Official/Spec] In Spring Boot, `spring.mvc.problemdetails.enabled` autoconfigures a `ResponseEntityExceptionHandler`, with order 0 (put your own advice ahead of it). Message codes `problemDetail.type.<FQN>`, `problemDetail.title.<FQN>` and `problemDetail.<FQN>` customize the output via `MessageSource`. — [Spring MVC Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)
- [Official/Spec] **Spring Framework 7.1 change:** `ProblemDetail.instance` is no longer set to the request path by default, aligning with RFC 9457's meaning of "a specific occurrence". — [Spring MVC Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)
- [Official/Spec] For `MethodArgumentNotValidException`, global and field errors are exposed as message arguments `{0}`/`{1}` for `detail`. The docs **do not** state that a per-field `errors` array is rendered by default, so add one yourself (for example by overriding `handleMethodArgumentNotValid` and putting an `errors` property in the map). — [Spring MVC Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)
- [Official/Spec] `@Valid` or `@Validated` on `@RequestBody` triggers argument validation (`MethodArgumentNotValidException`). Constraint annotations directly on method parameters trigger built-in **method validation** (since 6.1), which raises `HandlerMethodValidationException`. "Applications should handle both". To use the built-in method validation, **remove the class-level `@Validated`** from the controller; otherwise the AOP proxy is used. — [Spring MVC Validation](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-validation.html)
- [Official/Spec] Spring Data JPA treats an entity with a non-primitive version property as new when the version is `null`, and JPA treats 0 as the first persisted version. This is why a primitive `@Version` can't be used for new-entity detection. — [Spring Data JPA Entity Persistence](https://docs.spring.io/spring-data/jpa/reference/jpa/entity-persistence.html)

### Inferences
- **Optimistic-lock flow per write:**
  1. Parse `If-Match`. If missing, return 428 (custom `ErrorResponseException`).
  2. Load the aggregate and compare `"<id>-<version>"` with the header. If different, return 412.
  3. Apply the step and save. A concurrent writer who passed step 2 at the same moment is caught by JPA `@Version` at flush.
  4. Translate Spring's optimistic-locking exception to 412 (or 409 if following AIP-154).
  5. Return the new `ETag`.
  - `checkNotModified(etag)` can do step 2 for PUT/POST/DELETE, but an explicit compare is clearer for action endpoints.
- **Step payload polymorphism:** model step payloads as a sealed interface with Jackson `@JsonTypeInfo`/`@JsonSubTypes` (or one endpoint per step, `/process/{id}/steps/{stepName}`, with a concrete DTO each). Then Bean Validation runs on the concrete type through `@Valid` cascading. Per-step endpoints avoid needing validation groups.
- Use **Jakarta Bean Validation groups** with `@Validated(StepX.class)` only if one DTO is shared across steps. The Spring page fetched does not document groups on `@RequestBody`.
- Do not use `ShallowEtagHeaderFilter` for this API's writes. It hashes the response after the handler runs, so it cannot prevent a lost update.

### Gaps
- Not verified in this session from docs:
  - The exact exception type Spring Data JPA throws on a version conflict in Spring Data 4.x (expected: `ObjectOptimisticLockingFailureException`, a subclass of `OptimisticLockingFailureException`). Check the [Spring Data JPA Locking page](https://docs.spring.io/spring-data/jpa/reference/jpa/locking.html) and Javadoc.
  - Whether Spring Boot 4 renamed or defaulted `spring.mvc.problemdetails.enabled`.
  - Jackson 3 (Boot 4 default) specifics for `@JsonTypeInfo` with sealed interfaces.
  - Jakarta Bean Validation group semantics with `@Validated` on `@RequestBody` in Spring 7.
- No blog or opinion sources were gathered. All findings are Spec or Vendor.
