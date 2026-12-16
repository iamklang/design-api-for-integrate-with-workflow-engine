# Precedents and guidelines: step/action in PATH (Option A) vs in BODY (Option B)

Labels: [Official/Spec] = vendor reference docs, specs or published guidelines; [Vendor example] = an example inside vendor docs; [Community/opinion] = forums, catalogs, bug trackers.
Research date: 2026-12-15. Camunda 8 only.

## Q1. Jira Cloud REST v3 transitions — the canonical Option B example

### Takeaway
Jira uses one fixed endpoint per issue (`/issue/{key}/transitions`). The client picks the transition by `transition.id` in the body and discovers the allowed transitions plus their per-transition fields through `GET .../transitions?expand=transitions.fields`. Every kind of invalid transition comes back as a single generic `400`. That is the main weakness of this style, and real users complain about it.

### Cited Findings
- **Discovery endpoint.** `GET /rest/api/3/issue/{issueIdOrKey}/transitions` "Returns either all transitions or a transition that can be performed by the user on an issue, based on the issue's status." [Official/Spec] — [Jira Cloud OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json); human-readable page: [Issues API group](https://developer.atlassian.com/cloud/jira/platform/rest/v3/api-group-issues/)
- **Unknown or not-allowed transition on GET.** Asking for a transition that doesn't exist or isn't allowed returns 200 with "any empty transitions list", not an error. A user without the *Transition issues* permission also gets back no transitions. [Official/Spec] — [Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)
- **GET query params:** `expand`, `transitionId`, `skipRemoteOnlyCondition`, `includeUnavailableTransitions` ("Whether details of transitions that fail a condition are included in the response") and `sortByOpsBarAndStatus`. GET responses are 200, 401 and 404. [Official/Spec] — [Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)
- **`expand=transitions.fields`** "returns information about the fields in the transition screen for each transition. Fields hidden from the screen are not returned." Its stated purpose is "to populate the `fields` and `update` fields" in the POST. [Official/Spec] — [Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)
- **Shape of each transition (`IssueTransition` schema):** `id`, `name`, `to` (target status), `hasScreen`, `isAvailable`, `isConditional` ("Whether the issue has to meet criteria before the issue transition is applied"), `isGlobal`, `isInitial`, `looped` and `fields`. Each entry in `fields` is a `FieldMetadata` with `required`, `schema`, `allowedValues`, `operations`, `defaultValue` and `hasDefaultValue`. [Official/Spec] — [Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)
- **Example GET 200 (abridged):** `{"transitions":[{"id":"2","name":"Close Issue","hasScreen":false,"isAvailable":true,"to":{"name":"In Progress",...},"fields":{...}}, {"id":"711","name":"QA Review","hasScreen":true,"to":{"name":"Closed",...},"fields":{"summary":{"required":false,"operations":["set","add"],"allowedValues":["red","blue"],...}}}]}` [Vendor example] — [Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)
- **Action endpoint.** `POST /rest/api/3/issue/{issueIdOrKey}/transitions` "Performs an issue transition and, if the transition has a screen, updates the fields from the transition screen." [Official/Spec] — [Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)
- **POST body (`IssueUpdateDetails`):** `transition` ("Required when performing a transition"), `fields`, `update` ("fields included in here cannot be included in `fields`"), `historyMetadata` and `properties`. The vendor example is `{"transition":{"id":"5"},"fields":{"assignee":{"name":"bob"},"resolution":{"name":"Fixed"}},"update":{"comment":[{"add":{...}}]},"historyMetadata":{...}}`. [Official/Spec] + [Vendor example] — [Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)
- **The same body schema serves create, edit and transition.** `transition` is "optional when creating or editing an issue", so Jira reuses one generic payload type for every action. [Official/Spec] — [Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)
- **POST status codes:**
  - 204 on success.
  - **400** if "no transition is specified", if the user lacks permission, if "a field that isn't included on the transition screen is defined in `fields` or `update`", if a field appears in both, or if "the request is invalid for any other reason".
  - 401 and 404.
  - 409 "conflicting update".
  - 413 when a per-issue limit is hit.
  - 422 "configuration problem".
  - An experimental `preferFieldAssociatedErrors` query param returns field-level errors in `errors` instead of `errorMessages`.

  [Official/Spec] — [Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)
- **Per-transition validation is driven by the transition screen.** A field that is not on that transition's screen is rejected. Users report the "cannot be set" error when they send such a field. [Official/Spec] — [Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json); [Community/opinion] — [Atlassian Community thread](https://community.atlassian.com/t5/Jira-questions/Jira-API-Trying-to-update-filed-and-transition/qaq-p/1110015)
- **Criticism: discovery does not reveal validator-enforced required fields.** Users report that `expand=transitions.fields` does not show fields that workflow validators require. A related bug (JRACLOUD-41682, empty `fields`) was closed as Won't Fix. [Community/opinion] — [JRACLOUD-41682](https://jira.atlassian.com/browse/JRACLOUD-41682); [Community thread](https://community.atlassian.com/t5/Jira-questions/Get-Required-mandatory-transition-fields-using-REST-API/qaq-p/594308)
- **Criticism: opaque ids and a generic 400.** Users hit 400 "Transition id is not valid for this issue" because transition ids are specific to the current status and workflow, so ids cannot be hard-coded. [Community/opinion] — [Atlassian Community](https://community.atlassian.com/forums/Jira-questions/Rest-API-says-Transition-id-is-not-valid-for-this-issue-but-I/qaq-p/2158194); [Community thread on 400](https://community.atlassian.com/t5/Jira-questions/Transition-issue-via-API-returning-a-400/qaq-p/2018879)

### Inferences
- Jira's Option B works because Jira is a **generic, user-configurable workflow engine**. Transitions are tenant data (admin-defined), not API contract, so they cannot be paths or typed schemas. A business API with a fixed, known set of steps does not have that constraint.
- Option B needs a **discovery endpoint** (`GET transitions`) plus **runtime metadata for per-action fields**, because OpenAPI cannot type the body per action. Jira's own gaps (validators not exposed, a generic 400) show how hard it is to make that metadata complete.
- Jira returns 400, not 409 or 422, for "transition not allowed from current status". Jira's 409 means a concurrent-update conflict, not an invalid state.

### Gaps
- I did not find official Atlassian text explaining *why* they chose the body-based design. The rationale above is inferred.
- I could not confirm the exact text of the error message for an invalid transition id in official docs. It is only reported in community threads.

## Q2. Kubernetes subresources (`/status`, `/scale`, `/approval`) — Option A with fixed names

### Takeaway
Kubernetes splits a few operations into separate **fixed-name subresource paths**. The main reason is that each path gets its own authorization (RBAC) and its own update rules. Kubernetes also explicitly deprecated state-machine "phase" fields in favour of conditions. It never uses a variable action segment.

### Cited Findings
- **Definition of a subresource:** "Many simple resources are 'subresources', which are rooted at API paths of specific resources." `/status` is "Used to write just the status portion of a resource". `/scale` is "Used to read and write the count of a resource in a manner that is independent of the specific resource schema". `/binding` is "Used to bind a resource representing a user request". [Official/Spec] — [K8s API conventions](https://github.com/kubernetes/community/blob/master/contributors/devel/sig-architecture/api-conventions.md)
- **Why `/status` is a separate path:**
  - "Types with both spec and status stanzas can (and usually should) have distinct authorization scopes for them."
  - "The PUT and POST verbs on objects MUST ignore the status values."
  - "A /status subresource MUST be provided to enable system components to update statuses."
  - The separate endpoint lets "different rules to be applied to the update, and access to be appropriately restricted."

  [Official/Spec] — [K8s API conventions](https://github.com/kubernetes/community/blob/master/contributors/devel/sig-architecture/api-conventions.md)
- **Subresources are preferred for closely coupled actions.** Kubernetes "exposes additional endpoints for non-standard verbs", and some endpoints "may deviate from the strict REST pattern". The conventions prefer subresources for "alternative actions or views that are closely coupled to a single resource". [Official/Spec] — [K8s API conventions](https://github.com/kubernetes/community/blob/master/contributors/devel/sig-architecture/api-conventions.md)
- **Phases (state machines) are deprecated:**
  - "The pattern of using phase is deprecated. Newer API types should use conditions instead."
  - "Phase was essentially a state-machine enumeration field, that contradicted system-design principles."
  - "conditions are observations and not, themselves, state machines."

  [Official/Spec] — [K8s API conventions](https://github.com/kubernetes/community/blob/master/contributors/devel/sig-architecture/api-conventions.md)
- **Status codes:**
  - 400 means "the requested is invalid".
  - 409 covers "already exists" and update conflicts.
  - 422 means "cannot be completed due to invalid data".

  [Official/Spec] — [K8s API conventions](https://github.com/kubernetes/community/blob/master/contributors/devel/sig-architecture/api-conventions.md)
- **CSR approval is a dedicated subresource with its own RBAC:**
  - An approver needs `update` on `certificatesigningrequests/approval` and `approve` on `signers` (by signer name).
  - A signer needs `update` on `certificatesigningrequests/status` and `sign` on `signers`.
  - A CSR "must be approved before it can be signed" and "may also be denied".

  [Official/Spec] — [Kubernetes CSR docs](https://kubernetes.io/docs/reference/access-authn-authz/certificate-signing-requests/)

### Inferences
- Kubernetes is the strongest precedent for **"different step means different path, because each step needs a different authorization"**. Approve and sign are separate paths with separate RBAC verbs. A generic `{step}` path variable keeps that benefit, because authorization can still match on path. Option B loses it, because gateways and RBAC cannot see inside the body.
- The fixed set of subresources (status, scale, approval, binding, log, exec) is closer to **per-step endpoints** than to a generic `{step}` variable.

### Gaps
- The part of the conventions page after about 100k characters was not read. Exact wording on `/approval` in the conventions doc, and the `Approved`/`Denied` condition-type text, were not captured. See the [CSR v1 API reference](https://kubernetes.io/docs/reference/kubernetes-api/authentication-resources/certificate-signing-request-v1/) to confirm.

## Q3. Azure REST API guidelines and Google AIP-136 — per-action `:verb` paths

### Takeaway
Both Microsoft (Azure) and Google standardise **one URL per action**: `POST /{resource}:{verb}`. The verb is a fixed literal that matches a named RPC or method, and both say to use actions only when CRUD cannot model the behaviour. Neither documents a *variable* action segment, so a generic `{step}` variable is an extrapolation from these guides, not something they endorse.

### Cited Findings
- **Azure URL patterns.** Resource action: `https://.../<resource-collection>/<resource-id>:<action>?<input parameters>`, for example `users/Bob:grant?access=read`. Collection action: `.../<resource-collection>:<action>`. [Official/Spec] — [Azure REST API Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md#performing-an-action)
- **Azure rules:**
  - Use "a verb as the `<action>` component".
  - "use a POST operation for any action".
  - "return a `200-OK` when the action completes synchronously", and include a body even if empty.
  - Do not use an action when the behaviour "could reasonably be defined as one of the standard REST Create, Read, Update, Delete, or List operations".
  - Disallow ":" in resource ids to avoid collisions.

  [Official/Spec] — [Azure REST API Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)
- **Azure long-running actions** use `POST /UrlToExistingResource:<action>` and return `202 Accepted` with `operation-location`. Idempotency comes from the `Repeatability-Request-ID` header or a client `operation-id`. [Official/Spec] — [Azure REST API Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)
- **Google AIP-136, when to use custom methods.** Custom methods "should only be used for functionality that can not be easily expressed via standard methods". [Official/Spec] — [AIP-136](https://google.aip.dev/136)
- **AIP-136 rules:**
  - The URI ends in `:verb`, which must match the RPC name, with camelCase for multi-word verbs.
  - "`POST` **must** be used if the method has side effects or mutates resources."
  - For resource-based methods, `name` must be the only path variable.
  - Each method has its own `XxxRequest` and `XxxResponse` messages, which means a typed schema per action.

  [Official/Spec] — [AIP-136](https://google.aip.dev/136)
- **AIP-136 on declarative tools.** Declarative-friendly resources usually should not use custom methods, because declarative tools cannot tell how to handle them. [Official/Spec] — [AIP-136](https://google.aip.dev/136)
- **Microsoft Graph guidelines:**
  - "APIs SHOULD use resource-based designs with standard HTTP methods rather than operation resources."
  - "Operation resources are either functions or actions" (an action may change state).
  - Operations are the pattern to "Model complex business operations".

  [Official/Spec] — [Microsoft Graph REST API Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/graph/GuidelinesGraph.md)

### Inferences
- Azure, Google and Graph all express a step as **a distinct, named, typed operation**. That is closer to per-step endpoints (`.../tasks/{id}:approve`) than to a generic `PUT .../steps/{step}`. A generic `{step}` variable resembles them in URL shape but gives up the per-action typed request schema, which is their main point.
- None of these guides endorses putting the action name in the body of a single endpoint.

### Gaps
- None of the three guides explicitly addresses a *variable* action segment (`{action}` as a path parameter). The fetched text was silent on it, for or against.
- I did not separately fetch the Azure Resource Manager RPC (`POST .../providers/{ns}/{type}/{name}/{action}`). The data-plane Azure guideline above was used instead.

## Q4. Camunda 8 Orchestration Cluster REST API v2 — generic engine API (B-shaped payloads)

### Takeaway
Camunda's own API is **engine-generic**. One completion endpoint fits every user task, the payload is an untyped `variables` map, and the action is a free-text label. Message correlation picks the target by `name` in the body. Business meaning lives in BPMN, not in the API contract. That is why a business-facing API should wrap it with typed, step-specific contracts.

### Cited Findings
- **User task completion.** `POST /v2/user-tasks/{userTaskKey}/completion` "Completes a user task with the given key." It is strongly consistent and was added in 8.5. Completion waits for blocking task listeners. [Official/Spec] — [Camunda: Complete user task](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/specifications/complete-user-task/)
- **Completion body (`UserTaskCompletionRequest`):** `variables?: {[key: string]: unknown} | null` ("The variables to complete the user task with") and `action?: string | null`, "A custom action value that will be accessible from user task events", defaulting to "complete". [Official/Spec] — [Camunda TS client: UserTaskCompletionRequest](https://docs.camunda.io/docs/apis-tools/typescript/api-reference/index/type-aliases/UserTaskCompletionRequest/)
- **Completion status codes:**
  - 204 success.
  - 400 "The provided data is not valid."
  - 404 task not found.
  - **409 when the task is in the wrong state** (details in the body).
  - 500.
  - 503 under backpressure (`RESOURCE_EXHAUSTED`, retry with backoff).
  - 504 when a listener job is not completed in time.

  [Official/Spec] — [Camunda: Complete user task](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/specifications/complete-user-task/)
- **Message correlation.** `POST /v2/messages/correlation` "Publishes a message and correlates it to a subscription". It is not buffered; use publish message for buffering. Responses are 200, 400, 403, 404, 500 and 503. Required permissions are resolved at runtime from the matched subscription. [Official/Spec] — [Camunda: Correlate message](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/specifications/correlate-message/)
- **Correlation body (`MessageCorrelationRequest`):**
  - `name` (required), "The message name as defined in the BPMN process".
  - `correlationKey?`.
  - `variables?` (untyped object).
  - `tenantId?`.
  - `businessId?`, which enforces uniqueness for start events.

  [Official/Spec] — [Camunda TS client: MessageCorrelationRequest](https://docs.camunda.io/docs/apis-tools/typescript/api-reference/index/type-aliases/MessageCorrelationRequest/)
- **Example completion body:** a community forum answer shows `{"variables":{"orderId":...,"quantity":...},"action":"COMPLETED"}`. [Community/opinion] — [Camunda forum](https://forum.camunda.io/t/camunda-8-tasklist-api/61201)

### Inferences
- **How Camunda maps to A and B.**
  - The *URL* fixes a generic lifecycle verb (`/completion`), but the *business step* is not in the URL at all; it is identified by an opaque `userTaskKey`.
  - What the step means and what data it takes is implicit in the BPMN and the `variables` map. That is effectively Option B with an untyped body.
  - For messages, the action selector (`name`) is literally in the body. That is Option B.
- **Why to wrap it:**
  1. `variables` is untyped, so OpenAPI cannot validate per-step payloads.
  2. `userTaskKey` and BPMN message names leak engine internals to clients.
  3. Authorization is engine-level (PROCESS_DEFINITION / USER_TASK permissions), not business-level.
  4. The 409 "wrong state" and 503/504 backpressure semantics need translating into business errors.

  A wrapper can expose per-step or `{step}` paths with typed DTOs, then map them to `completion` or `messages/correlation` internally.
- Camunda returns **409 for wrong state**, unlike Jira's 400. Precedent is split on this.

### Gaps
- I did not find an official, fully worked curl example of the request body in the Camunda reference pages; they render the schema dynamically. Body fields are taken from the official TypeScript client type docs.

## Q5. Other notable precedents (Stripe, PayPal, GitHub, AWS Step Functions, Salesforce)

### Takeaway
Most widely used commercial APIs model state transitions as **fixed per-action sub-paths** (`/confirm`, `/capture`, `/cancel`, `/merge`), each with its own parameters. Body-selected actions show up in **token- or command-oriented integration APIs** (AWS Step Functions; Salesforce process approvals, unverified).

### Cited Findings
- **Stripe** exposes PaymentIntent transitions as separate POST sub-paths (`/v1/payment_intents/{id}/confirm`, `/capture`, `/cancel`), each with its own parameters. The error catalogue links `api/payment_intents/confirm`. [Official/Spec] — [Stripe API: confirm PaymentIntent](https://docs.stripe.com/api/payment_intents/confirm); [Stripe error codes](https://docs.stripe.com/error-codes)
- **Stripe invalid-state errors** use dedicated machine-readable codes:
  - `payment_intent_unexpected_state`: "The PaymentIntent's state was incompatible with the operation you were trying to perform."
  - `intent_invalid_state`.
  - `status_transition_invalid`: "The requested status transition isn't valid."
  - `charge_already_captured`.

  [Official/Spec] — [Stripe error codes](https://docs.stripe.com/error-codes)
- **PayPal Orders v2** uses per-action POST paths: `/v2/checkout/orders/{id}/confirm-payment-source`, `/authorize` ("Authorizes payment for an order") and `/capture` ("Captures payment for an order"). `PATCH` only "Updates an order with a `CREATED` or `APPROVED` status". [Official/Spec] — [PayPal Orders v2](https://developer.paypal.com/docs/api/orders/v2/)
- **GitHub merge.** `PUT /repos/{owner}/{repo}/pulls/{pull_number}/merge` takes `commit_title`, `commit_message`, `sha` (optimistic concurrency) and `merge_method` (merge, squash or rebase). It returns:
  - 200 merged.
  - **405** "Method Not Allowed if merge cannot be performed".
  - **409** when the head `sha` does not match.
  - 422 validation failed.

  `GET .../merge` returns 204 if merged and 404 if not. The docs now recommend an async merge API for merge queues and stacked PRs. [Official/Spec] — [GitHub REST: Pulls](https://docs.github.com/en/rest/pulls/pulls?apiVersion=2022-11-28#merge-a-pull-request)
- **AWS Step Functions `SendTaskSuccess`** (Option B-ish). The body is `{"output": "<json string>", "taskToken": "<token>"}`: the task is identified by an opaque token **in the body**, and the output is an untyped JSON string up to 262,144 bytes. Errors (InvalidToken, InvalidOutput, TaskDoesNotExist, TaskTimedOut "already been closed") all return **HTTP 400**. It is one of a fixed family of verbs (SendTaskSuccess, SendTaskFailure, SendTaskHeartbeat). [Official/Spec] — [AWS SendTaskSuccess](https://docs.aws.amazon.com/step-functions/latest/apireference/API_SendTaskSuccess.html)

### Inferences
- Pattern across these APIs:
  - **Business-domain APIs with a small, stable set of transitions** (payments, orders, PRs) choose per-action paths with typed parameters and specific state-error codes.
  - **Generic orchestration engines** (Jira workflows, Camunda, Step Functions) choose body-selected actions or tokens with untyped payloads, because the transitions are user-defined.
- **Status code for "invalid transition" is not standardised:**
  - Jira: 400.
  - Step Functions: 400.
  - GitHub: 405 (not mergeable) or 409 (sha mismatch).
  - Camunda: 409.
  - Stripe: 400 with a specific `code` (based on Stripe's general convention; the HTTP status was not confirmed on the fetched page).

### Gaps
- **Salesforce:** the Process Approvals REST page returned HTTP 403 to the fetcher, so this pattern is not verified in this session: `POST /services/data/vXX.X/process/approvals/` with `{"requests":[{"actionType":"Approve|Reject|Submit","contextId":...}]}`, which would be a clear Option B precedent. URL: [Salesforce Process Approvals](https://developer.salesforce.com/docs/atlas.en-us.api_rest.meta/api_rest/resources_process_approvals.htm).
- **ServiceNow** approval APIs were not researched (out of budget).
- **PayPal** 422 issue codes (e.g. ORDER_NOT_APPROVED) and HATEOAS `links` rel values were not visible on the fetched page.
- **Stripe** endpoint pages for capture and cancel were not individually fetched. The paths are as published in the Stripe API reference but were not re-verified in this session.

## Q6. Guideline stances on action endpoints, verb-free URLs and generic command endpoints

### Takeaway
The main guidelines either forbid verbs in URLs (Zalando) or allow **named, per-action** operations as a last resort (Azure, Google, Graph). None of the sources read endorses a single generic "commands" endpoint with the action name in the body. Zalando's "letter box" advice points towards **modelling the step as a sub-resource noun** (e.g. `POST /orders/{id}/cancellations`), not towards body-selected actions.

### Cited Findings
- **Zalando #138, "MUST avoid actions — think about resources":** "model your API around these using the standard HTTP methods as operation indicators". For example, create an article *lock* with PUT or POST "instead of using a lock action". [Official/Spec] — [Zalando RESTful API Guidelines #138](https://opensource.zalando.com/restful-api-guidelines/#138)
- **Zalando #141, "MUST keep URLs verb-free":**
  - "the only place where actions should appear is in the HTTP methods."
  - "In URLs, use only nouns."
  - Letter box example: "think of sending a message to cancel an order to the *cancellations* letter box on the server side."

  [Official/Spec] — [Zalando #141](https://opensource.zalando.com/restful-api-guidelines/#141)
- **Zalando #139, "SHOULD model complete business processes":** "An API should contain the complete business processes containing all resources representing the process." [Official/Spec] — [Zalando #139](https://opensource.zalando.com/restful-api-guidelines/#139)
- **Zalando #142, "MUST use domain-specific resource names".** [Official/Spec] — [Zalando #142](https://opensource.zalando.com/restful-api-guidelines/#142)
- **Azure:** actions are allowed only when CRUD does not fit (`actions-no-actions-for-crud`), as a POST to a named `:<action>`. [Official/Spec] — [Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)
- **Google:** custom methods only when standard methods "can not easily express" the behaviour, and they are discouraged on declarative-friendly resources. [Official/Spec] — [AIP-136](https://google.aip.dev/136)
- **Microsoft Graph:** prefer resource-based designs over operation resources. [Official/Spec] — [Graph Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/graph/GuidelinesGraph.md)
- **Kubernetes:** deprecates state-machine `phase` enums and prefers conditions. Separate subresources exist mainly for distinct authorization and update rules. [Official/Spec] — [K8s API conventions](https://github.com/kubernetes/community/blob/master/contributors/devel/sig-architecture/api-conventions.md)

### Inferences
- How each option sits against the guidelines:
  - **Generic `PUT /resources/{id}/steps/{step}`** is a fair match for Zalando if steps are nouns (`/steps/{stepName}` reads as a sub-resource, and PUT means "submit this step's data"). It also has Kubernetes-style per-path authorization.
  - **Per-action `:verb` paths** (Azure and Google) are the strongest fit for typed contracts.
  - **Option B (action in body)** has no guideline endorsement. It is defensible mainly for engine-generic or user-configurable workflows (Jira, Camunda's own API, Step Functions), and in practice needs a `GET` of allowed actions plus per-action field metadata.
- A neutral design rule follows from the precedents:
  - If the set of steps is fixed and owned by the API team, with distinct payloads and permissions, put the step in the path (per-step endpoints or a `{step}` noun segment with per-step schemas).
  - If steps are configured at runtime by tenants or admins, use a body selector plus a discovery endpoint, as Jira does.

### Gaps
- Zalando's section 10 text (e.g. #229 on idempotent POST/PATCH) was not read in full.
- No explicit statement for or against "RPC tunnelling" or a generic `/commands` endpoint was found in the guideline text read here. The claim that guidelines don't endorse it rests on the absence of such text plus the "avoid actions" rules.
- **JSON:API** was not researched. Its spec does not define custom actions (unverified this session).
- **CQRS command APIs and JSON-RPC** were not researched with primary sources (out of budget).
