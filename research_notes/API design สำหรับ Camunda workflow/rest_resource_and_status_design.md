# REST resource and endpoint design for a stateful multi-step workflow (process instance), status, and allowed next actions

Scope: endpoint shape for (a) start, (b) per-step submit with a different payload per step, (c) final confirm, (d) read status plus allowed next actions. Idempotency/ETag/concurrency and Camunda internals are out of scope (other researchers).

Labels: **[Official/Spec]** = published guideline/standard/spec text. **[Vendor example]** = how a real public API does it (evidence of practice, not a rule). **[Blog/opinion]** = forum/blog/individual view. Inferences are mine and are kept in the "Inferences" subsections only.

Source versions checked (fetched 2026-12-15):
- Google AIP-136 (created 2019-01-25; latest changelog entry 2026-06-09), AIP-216 (approved; latest changelog 2022-06-02), AIP-151 (latest changelog 2025-02-04) — https://google.aip.dev
- Zalando RESTful API Guidelines (living document; latest "Rule Changes" changelog entry 2026-03-16) — https://opensource.zalando.com/restful-api-guidelines/
- Microsoft Azure REST API Guidelines, vNext branch (latest history entry 2026-Oct-22; LRO section updated 2024-Mar-17) — https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md
- RFC 9110 HTTP Semantics (June 2022, Internet Standard) — https://www.rfc-editor.org/rfc/rfc9110.html
- OpenAPI Specification 3.1.1 (24 October 2024) — https://spec.openapis.org/oas/v3.1.1.html
- Spring HATEOAS reference 3.1.2 (2026-08-21) — https://docs.spring.io/spring-hateoas/docs/current/reference/html/

---

## Q1. How do recognized API guidelines model state transitions / non-CRUD actions?

### Takeaway
Two camps. Google (AIP-136/216) and Microsoft Azure explicitly allow a POST "custom method / action" with `:verb` syntax on the resource (`POST /things/{id}:submit`) and Google says state changes MUST go through such transition methods, never via Update. Zalando forbids verbs in URLs (MUST) and instead says to model actions as resources ("letter box" nouns, e.g. `PUT /article-locks/{id}`) and to model the complete business process as resources. Both camps agree: no generic RPC, the business resource is central, and long-running work gets an explicit status/operation resource.

### Cited Findings

**Google AIPs [Official/Spec]**
- AIP-136: custom methods "should only be used for functionality that can not be easily expressed via standard methods"; standard methods are preferred when they fit — [AIP-136](https://google.aip.dev/136)
- AIP-136: HTTP method must be GET or POST; POST must be used if the method has side effects or mutates data; URI uses a colon + verb (e.g. `:archive`), verb must match the RPC name, camelCase for multi-word verbs, body `"*"` — [AIP-136](https://google.aip.dev/136)
- AIP-136: for resource-based custom methods the path variable must be `name` and be the only variable in the path; names should be verb + noun and must not contain prepositions — [AIP-136](https://google.aip.dev/136)
- AIP-136: "declarative-friendly" resources usually should not employ custom methods (exception: rare imperative ops such as Move/Rename) — [AIP-136](https://google.aip.dev/136)
- AIP-136 latest changelog entry (2026-06-09) "Allow complex GET to be POST if necessary" — [AIP-136](https://google.aip.dev/136)
- AIP-216: a `State` enum "should not be updated through an update method", should not be set through Create either; use custom state transition methods instead — [AIP-216](https://google.aip.dev/216)
- AIP-216: transition method name should be verb + singular resource name; HTTP verb "must be `POST`"; URI `:` + custom verb; body `"*"`; response "should be the resource itself" (or an LRO `Operation` resolving to the resource); "Other fields may be included" in the request — [AIP-216](https://google.aip.dev/216)
- AIP-151: methods that "might take a significant amount of time to complete" return `google.longrunning.Operation`; rule of thumb 10 seconds; resources being created should still appear in Get/List and indicate they are not usable "generally with a state enum" — [AIP-151](https://google.aip.dev/151)
- AIP-151: failures that stop an operation from starting are returned as a normal error; failures during execution go into `Operation.error`; operations may expire (~30 days rule of thumb) — [AIP-151](https://google.aip.dev/151)

**Microsoft Azure REST API Guidelines [Official/Spec]**
- Action URL patterns: `https://.../<resource-collection>/<resource-id>:<action>?<input parameters>` and collection action `.../<resource-collection>:<action>`; example `.../users/Bob:grant?access=read` — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)
- `actions-use-post-method`: "use a POST operation for any action on a resource or collection"; `actions-action-name-is-verb`; `actions-no-actions-for-crud`: do not use an action when behavior could reasonably be a standard REST operation; disallow `:` in resource ids to avoid collisions — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)
- LRO: an operation should be an LRO when p99 response time > 1 s; return `202-Accepted` with an `operation-location` header pointing to a status monitor; SHOULD NOT return other 2xx on the initial LRO request; status monitor `status` values "NotStarted", "Running", "Succeeded", "Failed", "Canceled"; include `retry-after` while not complete; retain the status monitor at least 24 h — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)

**Zalando RESTful API Guidelines [Official/Spec — company guideline]**
- #141 MUST keep URLs verb-free: "The API describes resources, so the only place where actions should appear is in the HTTP methods. In URLs, use only nouns." Suggests the "letter box" metaphor: instead of `cancel` in the URL, send a cancel message to a cancellations letter box — [Zalando #141](https://opensource.zalando.com/restful-api-guidelines/#141)
- #138 MUST avoid actions — think about resources; example: instead of a lock action, `PUT /article-locks/{article-id}` — [Zalando #138](https://opensource.zalando.com/restful-api-guidelines/#138)
- #139 SHOULD model complete business processes: "An API should contain the complete business processes containing all resources representing the process"; rationale includes eliminating "implicit invisible dependencies" and preventing thin wrappers over databases that shift business logic to clients — [Zalando #139](https://opensource.zalando.com/restful-api-guidelines/#139)
- #143 MUST identify sub-resources via path segments `/resources/{resource-id}/sub-resources/{sub-resource-id}`; #145 nested URLs suit sub-resources that cannot exist outside the parent; #147 SHOULD use ≤ 3 sub-resource levels — [Zalando #143](https://opensource.zalando.com/restful-api-guidelines/#143), [#145](https://opensource.zalando.com/restful-api-guidelines/#145), [#147](https://opensource.zalando.com/restful-api-guidelines/#147)
- #253 MAY support asynchronous request processing: recommends an explicit job resource "that has a status and is different from the actual business resource" (`POST /report-jobs` → 201 + Location; poll `GET /report-jobs/{id}`); alternative `POST /reports` → 202 + Location, then `GET /reports/{id}` returns 200 or 202; "Do not use response code 204 or 404 instead of 202 here" — [Zalando #253](https://opensource.zalando.com/restful-api-guidelines/#253)
- #148: POST on a collection is the idiomatic create; for single resource create "SHOULD return 201 and the new resource object" with the URL in the Location header; POST is also for scenarios "that cannot be covered by the other methods sufficiently" — [Zalando #148](https://opensource.zalando.com/restful-api-guidelines/#148)

**Vendor practice [Vendor example]**
- Stripe PaymentIntent and PayPal Orders v2 both use verb sub-paths without colon (`POST /v2/checkout/orders/{id}/capture`, `/authorize`, `/confirm-payment-source`) — [PayPal Orders v2](https://developer.paypal.com/api/orders/v2/); Stripe confirm endpoint — [Stripe API: confirm](https://docs.stripe.com/api/payment_intents/confirm)

### Inferences
- For a workflow API, Google/Azure give a direct, rule-backed pattern for "transition" calls (`POST /applications/{id}:confirm`). Zalando's pattern is to model each step's data as a noun sub-resource (`PUT /applications/{id}/personal-info`) and to model "confirm" as a noun resource too (e.g. `POST /applications/{id}/confirmation` or `PUT .../submission`). Choose one guideline family per organization and apply it consistently; mixing styles is the real anti-pattern.
- "Model complete business processes" (Zalando #139) and "state changes only through transition methods" (AIP-216) both argue for a business-named resource (`/loan-applications/{id}`), not an engine-shaped API.

### Gaps
- Microsoft Graph guidelines (bound actions/functions, OData style) were not fetched; only Azure vNext was checked.
- JSON:API (jsonapi.org) has no state-machine or action guidance that I found; not fetched in detail.

---

## Q2. Candidate URL shapes and trade-offs; why not leak engine task IDs

### Takeaway
No guideline endorses a generic `POST /tasks/{taskId}/complete` for a public business API; all three families center the business resource. Shapes that each guideline does support: Google/Azure → `POST /applications/{id}:submitPersonalInfo` / `:confirm`; Zalando → noun sub-resources per step (`PUT /applications/{id}/personal-info`) plus noun resource for confirm. `POST /applications/{id}/steps/{stepName}` is a common middle ground but puts a variable "step name" in the path, which works against per-step OpenAPI schemas (see Q6).

### Cited Findings
- Google: resource-based custom method path variable must be `name` and "the only variable in the path" — i.e. the shape is `POST /v1/{name=applications/*}:verb`, one verb per method, not a variable step segment — [AIP-136](https://google.aip.dev/136) [Official/Spec]
- Google: transition method request "must include a resource name field" and "Other fields may be included" — so each transition can carry its own payload — [AIP-216](https://google.aip.dev/216) [Official/Spec]
- Azure: action = `POST .../<resource-id>:<action>`; do not use actions where standard CRUD fits — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md) [Official/Spec]
- Zalando: verbs MUST NOT be in URLs (#141); sub-resources via path segments (#143); model complete business process as resources (#139), which "eliminates implicit invisible dependencies between APIs" and avoids thin wrappers that "shift business logic to the clients" — [Zalando #139](https://opensource.zalando.com/restful-api-guidelines/#139), [#141](https://opensource.zalando.com/restful-api-guidelines/#141) [Official/Spec]
- Zalando "API First" principle calls for "abstraction from implementation aspects" — [Zalando guidelines intro](https://opensource.zalando.com/restful-api-guidelines/) [Official/Spec]
- Zalando #145: resources with a direct unique id should be top level; nesting is for sub-resources that cannot exist outside the parent — supports `/applications/{id}/personal-info` (owned) over `/tasks/{taskId}` (engine object) — [Zalando #145](https://opensource.zalando.com/restful-api-guidelines/#145) [Official/Spec]
- Camunda task IDs are generated at runtime when the token reaches the task; not derivable from the model — [Camunda forum](https://forum.camunda.io/t/getting-task-id-error-task-with-given-id-cant-be-found-task-is-null/29253) [Blog/opinion — community forum]
- Community suggestion: look up the single open task by process instance id + task name server-side rather than having the client hold a task id — [Camunda forum](https://forum.camunda.io/t/rest-call-current-task-id/13573) [Blog/opinion]
- BPMN element `id` maps to the task definition "key" in the Java API while the runtime task `id` is an autogenerated UUID — a common source of confusion — [camunda-bpm-users group](https://groups.google.com/g/camunda-bpm-users/c/4OQZ-vyH96g) [Blog/opinion]

### Inferences
Trade-off table (my synthesis from the cited rules):

| Shape | Guideline fit | Pros | Cons |
|---|---|---|---|
| `POST /applications/{id}/steps/{stepName}` | Not directly endorsed by any; Zalando-ish (noun "steps") | One route, easy to add steps | Payload type depends on a path variable → hard to type in OpenAPI (needs oneOf); step name leaks workflow structure; usually maps 1:1 to BPMN element ids |
| `PUT /applications/{id}/personal-info` (sub-resource per step) | Zalando #138/#141/#143 | Each step has its own schema, GET-able, idempotent PUT, re-editable before confirm | Ordering/"is this step allowed now" rules are implicit; more endpoints |
| `POST /applications/{id}:submitPersonalInfo` / `:confirm` | Google AIP-136/216, Azure actions | Explicit transitions, each with its own request schema; matches "state only via transition methods" | Violates Zalando #141; `:` in paths needs care in some frameworks/gateways |
| `POST /tasks/{taskId}/complete` (generic) | None | Zero code per step | Leaks engine ids/lifecycle; payload untyped (`variables` map); client must discover task id first (extra call, race when task changes); couples clients to BPMN refactors; authorization must be per task |

- Reasons not to expose engine task IDs (inference): (1) they are ephemeral runtime ids that change every time the token re-enters a task (loops, rework), so clients cannot cache/bookmark them; (2) they are engine-implementation detail, against "abstraction from implementation aspects" (Zalando) and against business-resource-centric modeling (AIP-216/Zalando #139); (3) changing the BPMN (splitting/merging tasks, migrating engines, Camunda 7 → 8 where task ids are different types) would be a breaking API change; (4) authorization and validation would have to happen per generic task, not per business step. The backend facade should resolve `(applicationId, step)` → current task server-side.
- For the "final confirm" step: Google/Azure style → `POST /applications/{id}:confirm` returning the application (or an operation if slow); Zalando style → a noun such as `POST /applications/{id}/confirmation` (201) or `PUT /applications/{id}/submission`.

### Gaps
- I found no official Camunda document that explicitly says "do not expose task ids to frontends via a public API"; the reasons above are inference supported by general guideline principles and forum discussion.

---

## Q3. Representing status: enum field, sub-state per step, documenting the state machine

### Takeaway
Use a single output-only lifecycle enum on the business resource (Google calls it `state`, reserves "status" for HTTP/gRPC; Azure/PayPal/Stripe use `status`). Make it extensible (clients must tolerate new values). Per-step progress belongs in separate fields, not in more top-level enum values. OpenAPI has no native state-machine construct; document transitions in descriptions and per-value `oneOf` descriptions (PayPal's pattern).

### Cited Findings
- AIP-216: enum should be called `State` (or end in `State`), nested in the resource; use "State," not "Status," since "Status" is reserved for HTTP/gRPC statuses — [AIP-216](https://google.aip.dev/216) [Official/Spec]
- AIP-216: state field should be "Output only" (AIP-203); not settable by Create/Update; transitions only via custom methods — [AIP-216](https://google.aip.dev/216) [Official/Spec]
- AIP-216 value naming: `ACTIVE` (not "ready"/"available"); completed actions as past participles (`-ED`); ongoing as present participles (`-ING`); "Each state must come with a use case for why it is necessary"; zero value `STATE_UNSPECIFIED` which resources should not return — [AIP-216](https://google.aip.dev/216) [Official/Spec]
- AIP-216 common states: resting `ACCEPTED, ACTIVE, CANCELLED, DELETED, FAILED, SUCCEEDED, SUSPENDED, VERIFIED`; active `CREATING, DELETING, PENDING, REPAIRING, RUNNING, SUSPENDING` — [AIP-216](https://google.aip.dev/216) [Official/Spec]
- AIP-216: avoid a State enum when there are very few values or states are not mutually exclusive (e.g. use `delete_time` instead of ACTIVE/DELETED) — [AIP-216](https://google.aip.dev/216) [Official/Spec]
- AIP-216: adding states is not breaking but "can break user code"; docs should encourage handling future values — [AIP-216](https://google.aip.dev/216) [Official/Spec]
- Azure: "use extensible enumerations unless you are positive that the symbol set will NEVER change"; document that new values may appear; removing values is breaking — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md) [Official/Spec]
- Zalando #240 enum values SHOULD be UPPER_SNAKE_CASE; #112 SHOULD use open-ended list of values via `examples` with description prefixed "Extensible enum" (the older `x-extensible-enum` approach was used "until October 2025"); extending a closed `enum` is an incompatible change — [Zalando #240](https://opensource.zalando.com/restful-api-guidelines/#240), [#112](https://opensource.zalando.com/restful-api-guidelines/#112) [Official/Spec]
- PayPal Orders v2 `order_status` enum: `CREATED, SAVED, APPROVED, VOIDED, COMPLETED, PAYER_ACTION_REQUIRED`; the OpenAPI schema documents each value via `oneOf` entries with a per-value `description` (e.g. PAYER_ACTION_REQUIRED: redirect the payer to the `"rel":"payer-action"` HATEOAS link) — [PayPal Orders v2 schema.json](https://developer.paypal.com/api/orders/v2/schema.json) [Vendor example]
- PayPal `PATCH /v2/checkout/orders/{id}` "Updates an order with a `CREATED` or `APPROVED` status" — allowed operation documented per state in prose — [PayPal Orders v2](https://developer.paypal.com/api/orders/v2/) [Vendor example]
- Stripe PaymentIntent `status`: `requires_payment_method, requires_confirmation, requires_action, processing, requires_capture, canceled, succeeded` — statuses named after what is needed next — [Stripe PaymentIntent object](https://docs.stripe.com/api/payment_intents/object) [Vendor example]
- AIP-151: resources under creation should appear in Get/List and indicate unusability "generally with a state enum" — [AIP-151](https://google.aip.dev/151) [Official/Spec]

### Inferences
- Suggested shape (inference): `state` (or `status` if org convention) = coarse lifecycle (`DRAFT`/`IN_PROGRESS`, `AWAITING_CONFIRMATION`, `SUBMITTED`/`PROCESSING`, `APPROVED`, `REJECTED`, `CANCELLED`, `EXPIRED`), plus `currentStep` (extensible enum of business step names) and `steps: [{name, status: NOT_STARTED|COMPLETED|..., completedAt}]` for per-step progress. Do not mirror BPMN activity ids as states; map them in the facade.
- Stripe's `requires_*` naming is a useful trick: the state itself tells the client what to do next, reducing the need for a separate actions list.
- Documenting the state machine: put the transition table in the `state` schema `description` and in each action operation's description ("allowed when state ∈ {…}; otherwise 409"); optionally a Mermaid diagram in the API docs. Zalando #163 notes clients find "links and usage description (depending on resource state) in the API reference definition anyway".

### Gaps
- No official OpenAPI construct for state machines exists in 3.1.1; I found no standard `x-` extension widely adopted for it.

---

## Q4. Advertising allowed next actions: hypermedia vs `allowedActions` array vs docs only

### Takeaway
Zalando explicitly does not generally recommend HATEOAS (#163, MAY) and requires level 2 (#162); if links are used, embed them in JSON (#164) and never via `Link` headers with JSON (#166). Google/Azure guidelines do not require runtime action discovery (state + docs). Real-world payment APIs show both runtime styles: PayPal returns HATEOAS `links` (`rel` + `href` + `method`), Stripe returns `status` + a `next_action` object. Spring HATEOAS supports state-dependent links/affordances and HAL-FORMS `_templates` if you go hypermedia.

### Cited Findings
- Zalando #162 MUST use REST maturity level 2; #163 MAY use level 3 — "We do not generally recommend to implement REST Maturity Level 3. HATEOAS comes with additional API complexity without real value in our SOA context" — [Zalando #163](https://opensource.zalando.com/restful-api-guidelines/#163) [Official/Spec]
- Zalando #163 reasons: client engineers find links and usage "(depending on resource state)" in the API reference anyway; generic HATEOAS clients are "a theoretical concept that we haven't seen working in practice"; OpenAPI tooling lacks HATEOAS support; hypermedia does not prevent manual client changes when the domain changes; "Hypermedia make sense for humans, less for SOA machine clients" and value is more likely in frontend/human-facing domains; HATEOAS is not forbidden if you see clear value — [Zalando #163](https://opensource.zalando.com/restful-api-guidelines/#163) [Official/Spec]
- Zalando #164 MUST use common hypertext control object (`href` required, link name = relation, use IANA relation names with hyphens → underscores); #166 MUST NOT use RFC 8288 `Link` headers with JSON entities — "we prefer links to be directly embedded in the JSON payload" — [Zalando #164](https://opensource.zalando.com/restful-api-guidelines/#164), [#166](https://opensource.zalando.com/restful-api-guidelines/#166) [Official/Spec]
- RFC 8288 Web Linking defines the `Link` header field and link relation types / IANA registry (the standard Zalando refers to) — [RFC 8288](https://www.rfc-editor.org/rfc/rfc8288.html) [Official/Spec]
- OpenAPI 3.1.1 Link Object "represents a possible design-time link for a response. The presence of a link does not guarantee the caller's ability to successfully invoke it"; unlike runtime links, it "does not require link information in the runtime response" — design-time documentation of "what can be called next" — [OAS 3.1.1 §4.8.20](https://spec.openapis.org/oas/v3.1.1.html#link-object) [Official/Spec]
- PayPal: responses include a `links` array; each link has `href` (required; "the key HATEOAS component that links a completed call with a subsequent call"), `rel` (required), `method` (optional, default GET) — [PayPal REST responses](https://developer.paypal.com/api/rest/responses/) [Vendor example]
- PayPal Orders create returns 201 with by default "a minimal response with the ID, status, and HATEOAS links"; sample links include `self`, `approve`, `edit`, and for PAYER_ACTION_REQUIRED a `payer-action` link — [PayPal Orders v2 schema.json](https://developer.paypal.com/api/orders/v2/schema.json) [Vendor example]
- Stripe `next_action`: "If present, this property tells you what actions you need to take in order for your customer to fulfill a payment"; `confirmation_method=manual` returns the PI to `requires_confirmation` after handling `next_action`s — [Stripe PaymentIntent object](https://docs.stripe.com/api/payment_intents/object) [Vendor example]
- Spring HATEOAS 3.1.2: affordances attach controller methods to a link (`link.andAffordance(afford(methodOn(Controller.class).update(null, id)))`, or `Affordances.of(...)`); HAL-FORMS (`application/prs.hal-forms+json`) renders affordances as `_templates` with `method`, `properties` (`required`, `regex`, `options`, ...), template named `default` if only one — [Spring HATEOAS reference](https://docs.spring.io/spring-hateoas/docs/current/reference/html/) [Official/Spec — framework docs]
- Spring HATEOAS `RepresentationModelProcessor`: "Inject any services needed to conditionally add other links (e.g. `cancel`, `amend`) that are driven by state", and can use Spring Security to "add, remove, or revise links based upon the current user's context" — [Spring HATEOAS reference](https://docs.spring.io/spring-hateoas/docs/current/reference/html/) [Official/Spec — framework docs]

### Inferences
- Three options ranked by cost/benefit for a typical SPA/mobile frontend backed by one team (inference):
  1. **Docs only** (state + documented transition table) — cheapest; fully compliant with Zalando #162/#163 and Google/Azure. Client re-implements the rules (duplication risk).
  2. **Simple `allowedActions` array** of extensible-enum action names (e.g. `["SUBMIT_INCOME", "CANCEL"]`), computed server-side from state + user permissions — the server stays the single source of truth for "what is enabled", works with plain OpenAPI, no hypermedia library. Not a named pattern in any guideline I checked; closest analogues are Stripe `next_action` (single next action) and PayPal link `rel`s.
  3. **Embedded links / HAL-FORMS** (`_links.confirm`, `_templates`) — most self-describing, Spring HATEOAS supports it; Zalando says use only with clear value; if used, embed in JSON (#164/#166) not `Link` headers.
- Whatever is advertised, the server must still enforce the transition and return an error (Q5) — OAS itself states a link "does not guarantee" the call succeeds.
- Middle ground that keeps level 2 typing: `allowedActions: [{ "action": "SUBMIT_INCOME", "href": "/applications/123/income", "method": "PUT" }]` — this is effectively PayPal's link object with a typed `action` instead of free `rel`.

### Gaps
- HAL-FORMS spec page (rwcbook.github.io/hal-forms) and HAL draft were not fetched directly; HAL-FORMS details come from Spring HATEOAS docs.
- Did not verify the full list of Stripe `next_action.type` values (e.g. `redirect_to_url`, `use_stripe_sdk`) from the fetched page — the collapsed field was not expanded.
- No guideline found (Google, Azure, Zalando) that names an `allowedActions`/`availableActions` field.

---

## Q5. HTTP status codes: start, step accepted, action not allowed in current state, not found, terminal

### Takeaway
Start: 201 + Location if the instance resource exists when you respond; 202 only if creation itself is async (Azure: 202 + `operation-location` for LROs). Step accepted: 200 with the updated resource (Google: transition returns the resource). Wrong state: sources disagree — RFC 9110 409 fits literally ("conflict with the current state of the target resource"), PayPal uses 409 for this; Google maps it to `FAILED_PRECONDITION` = HTTP 400; Zalando says 422 "do not use" and 400 for business-validation failure. Payload validation failure: 400 (Zalando, Google) or 422 (RFC 9110 definition, PayPal). Terminal/expired: keep returning the resource with a terminal state (200 on GET); 410 is optional and rarely used.

### Cited Findings
- RFC 9110 §15.3.2 201: "the request has been fulfilled and has resulted in one or more new resources being created"; primary resource identified by `Location` header (or target URI) — [RFC 9110 §15.3.2](https://www.rfc-editor.org/rfc/rfc9110.html#name-201-created) [Official/Spec]
- RFC 9110 §15.3.3 202: "accepted for processing, but the processing has not been completed"; "intentionally noncommittal"; the representation "ought to describe the request's current status and point to (or embed) a status monitor" — [RFC 9110 §15.3.3](https://www.rfc-editor.org/rfc/rfc9110.html#name-202-accepted) [Official/Spec]
- RFC 9110 §15.5.1 400: server cannot or will not process due to "something that is perceived to be a client error" — [RFC 9110 §15.5.1](https://www.rfc-editor.org/rfc/rfc9110.html#name-400-bad-request) [Official/Spec]
- RFC 9110 §15.5.10 409: "could not be completed due to a conflict with the current state of the target resource ... used in situations where the user might be able to resolve the conflict and resubmit"; server SHOULD include enough info to recognize the source of the conflict — [RFC 9110 §15.5.10](https://www.rfc-editor.org/rfc/rfc9110.html#name-409-conflict) [Official/Spec]
- RFC 9110 §15.5.11 410: access "no longer available ... likely to be permanent"; if unsure use 404; "not necessary to mark all permanently unavailable resources as 'gone'" — [RFC 9110 §15.5.11](https://www.rfc-editor.org/rfc/rfc9110.html#name-410-gone) [Official/Spec]
- RFC 9110 §15.5.21 422: content type understood, syntax correct, but "unable to process the contained instructions" — [RFC 9110 §15.5.21](https://www.rfc-editor.org/rfc/rfc9110.html#name-422-unprocessable-content) [Official/Spec]
- RFC 9110 §15.5.5 404: no current representation or "not willing to disclose that one exists" — [RFC 9110 §15.5.5](https://www.rfc-editor.org/rfc/rfc9110.html#name-404-not-found) [Official/Spec]
- Google AIP-216: for disallowed transitions "the service must error with `FAILED_PRECONDITION` (HTTP 400)" — [AIP-216](https://google.aip.dev/216) [Official/Spec] — **conflicts with** RFC 9110 409 wording and PayPal practice below.
- Zalando status table: 202 "The request was successful and will be processed asynchronously", only for methods that change something (plus GET for still-being-created); 409 "cannot be completed due to conflict with the current state of the target resource" and "MUST be documented" if used; 422 "do not use" — "400 already covers most use-cases"; 400 "Should also be delivered in case of input payload fails business logic / semantic validation (instead of using 422)"; 410 "do not document" unless needed to distinguish from 404 — [Zalando status codes](https://opensource.zalando.com/restful-api-guidelines/#http-status-codes-and-errors) [Official/Spec]
- Zalando #148: create SHOULD return 201 + Location; async create SHOULD be 202 — [Zalando #148](https://opensource.zalando.com/restful-api-guidelines/#148) [Official/Spec]
- Azure: initial LRO request returns `202-Accepted` with `operation-location`; SHOULD NOT return any other 2xx; validation failure → `400-Bad Request`; no explicit rule found for "invalid resource state" — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md) [Official/Spec]
- PayPal capture endpoint responses: 201 (non-idempotent success), 200 (idempotent retry), 202 (accepted, not complete), 409 "returned when the requested operation is not allowed because the ord[er state]…", 422 "semantically incorrect, or failed business validation" — [PayPal Orders v2 schema.json](https://developer.paypal.com/api/orders/v2/schema.json) [Vendor example]
- AIP-151: errors that prevent an operation from starting → normal error response; errors during execution → `Operation.error` — [AIP-151](https://google.aip.dev/151) [Official/Spec]

### Inferences
- Recommended mapping for this workflow API (inference, aligned with RFC 9110 + Zalando + PayPal; note it deviates from Google's 400):
  - `POST /applications` → **201** + `Location` + body (instance created synchronously, engine start is fast). Use **202** + status monitor only if start is genuinely async (Azure rule: p99 > 1 s).
  - Step submit / confirm → **200** + updated resource (state, currentStep, allowed actions). If confirm kicks off long back-office processing, still return 200 with `state: SUBMITTED/PROCESSING` (the resource is the status monitor) or 202 if you model an operation.
  - Payload invalid (schema/field rules) → **400** (Zalando/Google) or **422** (RFC 9110/PayPal) — pick one and document; use `application/problem+json`.
  - Action not allowed in current state (e.g. confirm before all steps, submit after confirm) → **409** with problem detail including current `state` and `allowedActions` (fits RFC 9110 "user might be able to resolve"). If you follow Google AIPs strictly, use 400 + `FAILED_PRECONDITION`.
  - Unknown application id or not visible to caller → **404**.
  - Terminal (cancelled/expired/completed) → GET still **200** with terminal state; write attempts → **409**. Use **410** only if the instance is purged and you want to signal permanence.

### Gaps
- Microsoft Graph's status code conventions for bound actions were not checked.

---

## Q6. Per-step payload schemas in OpenAPI 3.1: oneOf + discriminator vs separate endpoints

### Takeaway
OpenAPI 3.1.1 makes `discriminator` only a hint for `oneOf/anyOf/allOf`; it "MUST NOT change the validation outcome", and the discriminating property should be required. That makes a single `POST /applications/{id}/steps/{stepName}` with `oneOf` workable but weaker (path variable and body type are not linked in the spec). Separate endpoints/operations per step (each with its own `requestBody` schema) are the approach implied by Google (one request message per custom method) and Zalando (one sub-resource per step).

### Cited Findings
- OAS 3.1.1 §4.8.25: when payloads "may be one of a number of different schemas, a Discriminator Object gives a hint about the expected schema"; "discriminator MUST NOT change the validation outcome of the schema" — [OAS 3.1.1 Discriminator Object](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object) [Official/Spec]
- OAS 3.1.1: `propertyName` REQUIRED and "SHOULD be required in the payload schema, as the behavior when the property is absent is undefined"; `mapping` maps payload values to schema names/URIs; discriminator is "legal only when using one of the composite keywords `oneOf`, `anyOf`, `allOf`"; with oneOf/anyOf "all possible schemas MUST be listed explicitly" — [OAS 3.1.1 Discriminator Object](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object) [Official/Spec]
- AIP-136/216: each custom/transition method has its own request message named after the RPC (`<Rpc>Request`), i.e. one typed payload per action — [AIP-136](https://google.aip.dev/136), [AIP-216](https://google.aip.dev/216) [Official/Spec]
- Azure: `json-use-discriminator-for-polymorphism` (define a discriminator, recommended name `kind`), discriminator SHOULD be an extensible enum, and SHOULD NOT allow PATCH to change it — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md) [Official/Spec]
- Zalando #163 notes OpenAPI tooling "doesn't provide sufficient support for HATEOAS" — relevant because generic step endpoints rely more on runtime discovery — [Zalando #163](https://opensource.zalando.com/restful-api-guidelines/#163) [Official/Spec]

### Inferences
- Prefer **one operation per step** (`PUT /applications/{id}/personal-info` or `POST /applications/{id}:submitPersonalInfo`), each with its own `requestBody` schema and `operationId`. Benefits: exact validation (Bean Validation per DTO in Spring), clean generated clients, per-step docs/examples, per-step authorization, and the OpenAPI document itself becomes the step catalogue.
- Use `oneOf` + `discriminator` (`propertyName: stepType`, explicit `mapping`) only if steps are truly dynamic/configurable at runtime. Then the server must cross-check `{stepName}` path vs `stepType` body (OAS cannot express that link), and many code generators handle `oneOf` + discriminator unevenly (inference; not verified per generator here).
- Response for every step should be the same `Application` representation (state + currentStep + allowed actions), so the client always learns "what next" from one schema — consistent with AIP-216 "response should be the resource itself".

### Gaps
- Did not benchmark specific OpenAPI generators (openapi-generator, springdoc) for oneOf/discriminator fidelity; that claim is inference.
