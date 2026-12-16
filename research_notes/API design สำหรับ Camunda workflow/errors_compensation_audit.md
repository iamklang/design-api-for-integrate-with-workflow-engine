# Errors, compensation, and audit/history for a multi-step workflow API backed by Camunda 7 and 8

Scope: a business API where the client starts a process, submits steps with different data, and confirms at the end. Sources were fetched on 2026-12-15. Current docs versions seen: **Camunda 8.10** (docs.camunda.io "current"), **Camunda 8.9** (released 14 Apr 2026), and **Camunda 7.24** (docs.camunda.org "latest", with an end-of-life banner pointing to C8 migration). Spring Modulith reference is **2.2.0**.

Labels: **[Official docs/spec]** means Camunda, Spring, IETF, or a published API guideline. **[Vendor blog]** means camunda.com blog or Camunda staff talks. **[Community/opinion]** means forums, pattern catalogs, and third-party blogs. Text under "Inferences" is my own reasoning, not taken from a source.

---

## 1. How technical and business errors flow from the engine to the API client

### Takeaway
Camunda separates **technical reactions** from **business reactions**:
- Technical reactions are retries. When retries run out, the engine raises an **incident**, the instance stops at that element, and an operator fixes it.
- Business reactions are BPMN errors (`throwError` in C8, `BpmnError` in C7), caught by error boundary events or error event subprocesses and modeled as process paths.

In C8 the worker and the engine never share a transaction. So apart from synchronous input validation in the API layer, most failures reach the client **asynchronously**, as a process or business state the client reads back. They are not the HTTP response to the call that caused them.

### Cited findings

**Camunda 8: worker outcomes, retries, incidents**
- [Official docs/spec] A C8 worker ends a job with `CompleteJob`, `FailJob`, or `ThrowError`. For `ThrowError`, the page says: "A BPMN error is reported, which typically is handled on the BPMN level." The worker and the engine share no transaction. — [C8 Best Practices: Deal with problems and exceptions (8.10)](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- [Official docs/spec] Retries: the worker sets the remaining retry count, usually decremented on each attempt. At zero, "an incident is raised and the job is not retried until the incident is resolved." The guidance asks for meaningful error messages because an operator reads them in Operate. — [same page](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- [Official docs/spec] The fail-job command carries the remaining retries, set by the worker, plus an optional "retry back off". The back off "allows waiting for a specified amount of time before retrying the job". Without one, "the job is immediately retried." Job timeout makes Zeebe "reassign the job to another job worker" and does not use up retries. The timeout can be changed with `UpdateJobTimeout`. — [C8 Job workers concept (8.10)](https://docs.camunda.io/docs/components/concepts/job-workers/)
- [Official docs/spec] "Zeebe is an 'at least once' system with respect to job delivery and that worker code must be idempotent." If two workers complete the same job, the second completion is rejected with `NOT FOUND`. — [C8 Job workers](https://docs.camunda.io/docs/components/concepts/job-workers/)
- [Official docs/spec] Business vs technical: "we recommend talking about business reactions, which are modeled in your process, and technical reactions" (retries/incidents). Also: "Even a technical problem can qualify for a business reaction." And: "You don't want to model the retrying, as you would have to add it to each and every service task." — [C8 Best Practices](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- [Official docs/spec] Rule of thumb from the same page: model **expected** outcomes with gateways and data. Use error boundary events for **exceptional** cases where no result can be produced. — [C8 Best Practices](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- [Official docs/spec] "if a BPMN error is not handled anywhere in the process, Camunda 8 raises an incident." So an uncaught business error becomes an operational incident. — [C8 Best Practices](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- [Official docs/spec] Incident causes in C8:
  - a job failed with no retries left
  - a condition did not evaluate to a boolean
  - a timer expression returned the wrong type
  - a decision could not be evaluated
  - an uncaught BPMN error
  - secret resolution failed (`SECRET_RESOLUTION_ERROR`, `MESSAGE_SIZE_EXCEEDED`)

  The instance "is stuck at a particular point and requires user interaction to resolve the problem." — [C8 Incidents concept (8.10)](https://docs.camunda.io/docs/components/concepts/incidents/)
- [Official docs/spec] Resolving a C8 incident:
  1. Fix the cause (for example, set variables with `newSetVariablesCommand`).
  2. For job incidents, raise retries with `newUpdateRetriesCommand(jobKey).retries(n)`.
  3. Call `newResolveIncidentCommand(incidentKey)`.

  Resolving does not re-check right away: "Camunda checks it again only when a worker next activates the job." If the problem is still there, a new incident is raised. Operate is the recommended tool, and the client API works too. — [C8 Incidents](https://docs.camunda.io/docs/components/concepts/incidents/)
- [Official docs/spec] Agentic or AI-agent tool calls follow the same retry and incident behavior. — [C8 Best Practices (8.10)](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- [Official docs/spec] The C8 best-practice page has **no** guidance on retry backoff values, synchronous request/response error mapping, or escalation. — [C8 Best Practices](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)

**Camunda 7: transactions, exceptions to the caller, failed jobs**
- [Official docs/spec] In C7, exceptions in synchronous execution "are thrown to the client, meaning that the current transaction is rolled back". The state returns to the last wait state. Engine errors reach the API caller as Java exceptions. — [C7 Error handling (7.24)](https://docs.camunda.org/manual/latest/user-guide/process-engine/error-handling/)
- [Official docs/spec] If the service call is made asynchronous, the exception is stored in the engine database and the job's retry counter goes down. "Users see no error." Once retries run out, Cockpit shows the failed job. Retries can be reset with `setJobRetries(jobId, 1)`. — [C7 Error handling](https://docs.camunda.org/manual/latest/user-guide/process-engine/error-handling/)
- [Official docs/spec] In C7, error boundary events make "most sense on an embedded subprocess, a call activity or a Service Task". Non-error results should go into a variable and an XOR gateway. Engine exceptions carry codes (for example, 1 = `OptimisticLockingException`) so clients can check codes instead of parsing messages. — [C7 Error handling](https://docs.camunda.org/manual/latest/user-guide/process-engine/error-handling/)
- [Official docs/spec] Incidents and failed jobs show in C7 Cockpit. Incidents are recorded in history only at history level FULL (see section 3). — [C7 History configuration (7.24)](https://docs.camunda.org/manual/latest/user-guide/process-engine/history/history-configuration/)

**HTTP error mapping**
- [Official docs/spec] RFC 9457 obsoletes RFC 7807. It uses the media type `application/problem+json` (§1). Members:
  - `type`: a URI reference; when absent it defaults to `about:blank` (§3.1.1)
  - `status`: "only advisory", and the same code MUST be used in the real HTTP response (§3.1.2)
  - `title`: should not change between occurrences (§3.1.3)
  - `detail`: should help the client fix the problem, not give debugging info (§3.1.4)
  - `instance` (§3.1.5)
  - extension members, which clients MUST ignore if unknown (§3.2)

  — [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html)
- [Official docs/spec] RFC 9457 on `type` URIs: they may be non-resolvable, and consumers "SHOULD NOT automatically dereference" them (§3.1.1). If resolvable, they "SHOULD resolve to HTML documentation" (§4). Generators should not expose implementation details such as stack dumps (§5). With multiple problems, return the most relevant or urgent one (§3). — [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html)
- [Official docs/spec, published company guideline] Zalando RESTful API Guidelines rules:
  - #176 MUST support problem JSON
  - #177 MUST not expose stack traces
  - #220 MUST use most specific HTTP status codes
  - #150 SHOULD only use most common HTTP status codes
  - #153 MUST use code 429 with headers for rate limits
  - #229 SHOULD consider designing POST/PATCH idempotent
  - #231 SHOULD use secondary key for idempotent POST
  - #230 MAY support `Idempotency-Key` header
  - #253 MAY support asynchronous request processing

  — [Zalando RESTful API Guidelines](https://opensource.zalando.com/restful-api-guidelines/)

### Inferences
- **Two channels to the client.**
  - (a) **Synchronous rejection** before the engine is involved, or when it refuses the command. Examples: schema or field validation → **422** (or 400). Step submitted in the wrong state, a duplicate confirm, or a version or ETag mismatch → **409** (412 with If-Match). Engine or secondary storage unreachable → **503**, with `Retry-After` when known. Engine call timed out with an unknown outcome → **504**, and the client retries with the same `Idempotency-Key`.
  - (b) **Asynchronous outcome.** Anything raised by workers after the request committed (BPMN errors, incidents) shows up as a **business status** on the workflow resource (for example `REJECTED`, `NEEDS_ATTENTION`, `FAILED`, `COMPENSATING`, `CANCELLED`). Return 202 for a step whose processing runs in the background.
- **Map BPMN errors to business outcomes, not to HTTP 5xx.** A caught `throwError`/`BpmnError` (for example `CREDIT_CHECK_REJECTED`) should drive a modeled path, such as a rejected end or a "fix data" user task. The API then shows the result as a state plus a machine-readable `reasonCode`. Reuse the same identifier as the RFC 9457 `type` URI suffix (for example `https://api.example.com/problems/credit-check-rejected`) when a later client action hits that state and gets a 409.
- **While an incident is open, the API should not expose engine internals.** Show a neutral status such as `PROCESSING_DELAYED` or `NEEDS_ATTENTION` and a correlation or reference ID for support. Do not show the incident message or stack. This follows RFC 9457 §5 and Zalando #177. Get incident status from Operate or the C8 REST search API, or from the app's own failure event (see section 3). Polling Operate on every GET is not recommended.
- **Retry policy belongs in the worker and the BPMN retries attribute, not in the API.** Use `retryBackoff` for transient downstream failures. Convert to `throwError` only when there is a meaningful business reaction, per Camunda's own rule.
- **C7 embedded engine can make the first error synchronous.** If the step submission runs service tasks in the same transaction (no async-before), a delegate exception rolls back the API call and can be mapped straight to 4xx or 5xx. In C8 that never happens, so design the API for eventual outcomes from the start if migration is planned.

### Gaps
- No official Camunda guidance was found on how a business API should surface incidents or BPMN errors to its own clients. The C8 best-practice page states it does not cover synchronous request/response.
- Zalando's full text on 409/422/503/504 and on 202 asynchronous processing was not read (the page was truncated). Only the rule titles above are verified.
- C7 details on `BpmnError` from JavaDelegate, `failedJobRetryTimeCycle` (default 3 retries), and External Task `handleFailure` vs `handleBpmnError` were not fetched this session. See the C7 Job Executor and External Tasks pages under https://docs.camunda.org/manual/latest/user-guide/process-engine/.
- C8 escalation events and timer boundary events (for example, "step not submitted within N days" via a non-interrupting timer with an ISO 8601 duration) were not fetched. Check https://docs.camunda.io/docs/components/modeler/bpmn/escalation-events/ and https://docs.camunda.io/docs/components/modeler/bpmn/timer-events/.

---

## 2. Undo and compensation after partial completion or after a rejected or cancelled confirm

### Takeaway
Camunda's official position is the **Saga** idea: "when you can't roll back tasks, you undo them", using BPMN compensation events that link each task to its undo task.
- C7 has long supported compensation.
- C8 added "BPMN compensation events and handlers" in **8.5** (released 9 Apr 2024).

Compensation runs handlers **only for completed activities** in scope. It does not reach into child processes (call activities). Plan cancel and withdraw API actions around this.

### Cited findings
- [Official docs/spec] "when you can't roll back tasks, you undo them." "Camunda supports this through BPMN compensation events, which can link tasks with their undo tasks." The page names a "business transaction" with all-or-nothing semantics at the business level, temporary inconsistency, and eventual consistency: "you need to take measures to get back to a consistent state eventually". It lists three strategies: ignore, apologize, or resolve. — [C8 Best Practices: Deal with problems and exceptions](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- [Official docs/spec] The C8 8.5 release notes list "BPMN compensation events and handlers Zeebe": "BPMN compensation events and handlers allow you to undo or reverse the effects of activities". — [C8 8.5 release notes](https://unsupported.docs.camunda.io/8.5/docs/reference/release-notes/850/); also [Camunda 8.5 release blog (Vendor blog)](https://camunda.com/blog/2024/04/camunda-8-5-release/)
- [Community/opinion] Before 8.5, forum answers confirmed C8 lacked compensation and pointed to 8.5 as the target. — [Camunda forum: How does Camunda 8 handle Compensation Event?](https://forum.camunda.io/t/how-does-camunda-8-handle-compensation-event/38533)
- [Official docs/spec] C8 compensation semantics (8.10 docs):
  - **Boundary event and handler.** A compensation boundary event links an activity to a compensation activity (marked as a compensation handler). Only one compensation boundary event per activity.
  - **Throw and end events.** Intermediate throw and end events "invoke all compensation handlers of completed activities". Handlers for active or terminated activities are skipped. The throw event waits until the invoked handlers finish.
  - **Order and targeting.** No order is guaranteed. `activityRef` can target one activity.
  - **Subprocesses.** Completed embedded subprocesses are compensated. Active or terminated ones are not. "Compensation handlers of child processes are not invoked."
  - **Multi-instance.** The handler runs once, after all instances complete.
  - **Event subprocesses.** These can contain compensation throw or end events, often paired with an error event subprocess.

  — [C8 Compensation events](https://docs.camunda.io/docs/components/modeler/bpmn/compensation-events/) and [C8 Compensation handler](https://docs.camunda.io/docs/components/modeler/bpmn/compensation-handler/)
- [Official docs/spec] C7 cancel and compensation events reference, for historical comparison. C7 also supports transaction subprocesses with cancel events. — [C7 Cancel and Compensation Events (7.7 docs)](https://docs.camunda.org/manual/7.7/reference/bpmn20/events/cancel-and-compensation-events/)
- [Vendor blog] Bernd Rücker's "Lost in Transaction" talks frame the saga as a business transaction with compensation and **temporary** inconsistency. His open-source trip-booking saga is modeled in BPMN. — [QCon London slides (PDF)](https://archive.qconlondon.com/system/files/presentation-slides/bernd_ruecker_-_lost_in_transaction_qcon_london.pdf); [flowing-trip-booking-saga (GitHub)](https://github.com/plexiti/flowing-trip-booking-saga)
- [Vendor blog] A Camunda blog post (2012, updated 2021) lists Hohpe's failure-handling strategies: write-off, retry, compensation, and two-phase commit. — [camunda.com blog](https://camunda.com/?p=18236)
- [Community/opinion] Example C8 compensation model from a Camunda developer-relations engineer. — [NPDeehan/Compensation-Example-Camunda8](https://www.github.com/NPDeehan/Compensation-Example-Camunda8); marketplace blueprint: "you can't rely on rollbacks" in event-based distributed architecture — [Camunda Marketplace: compensation example](https://marketplace.camunda.com/en-US/apps/437443/compensation-example)
- [Community/opinion] Forum reports that compensation "isn't triggered unless a subprocess completes". This matches the documented rule that only completed scopes are compensated. — [forum thread](https://forum.camunda.io/t/compensation-events-dont-appear-to-be-triggered-unless-a-subprocess-completes/54669)

### Inferences
- **Do not let "cancel" mean "cancel the process instance" when side effects must be undone.** Cancelling an instance (Operate or the API) **terminates** it. Compensation handlers apply to completed activities and are triggered by compensation throw or end events. Terminating does not run them. (This is my reading of the docs, not a sourced quote.) Model `cancel` or `withdraw` as a **message**, for example a `CancelRequested` message that triggers an interrupting event subprocess containing a compensation end event. The API then does `POST /workflows/{id}/cancellation`, which publishes or correlates the message and returns 202 with status `CANCELLING`. Use raw process instance cancellation only as an admin operation when there is nothing to undo.
- **Rejected confirm.** If the final "confirm" step is rejected (by business rules or an approver), route through an error boundary event or gateway to a compensation throw event. This undoes completed reservations from earlier steps (holds, provisional records). The API shows `REJECTED` and then `COMPENSATED`. Give each undo step an idempotent, explicit operation (`releaseHold(holdId)`), since workers are at-least-once.
- **Withdraw before confirm.** If earlier steps only wrote **draft** data in the app DB and had no external side effects, withdraw does not need compensation. Mark the draft withdrawn and end the process via the message path. Prefer designs where steps stay provisional until confirm. This keeps the saga small.
- **Call activities.** Because "compensation handlers of child processes are not invoked", put compensatable steps in the parent process or an embedded subprocess. If they must be in a child process, add explicit compensation logic in the child.
- **Timeouts.** "Step not submitted within N days" fits a non-interrupting timer boundary on the user task or receive task for reminders (escalation), plus an interrupting timer that leads to expiry and compensation. The API shows `EXPIRED`. This is a design pattern. The timer and escalation semantics were not verified this session (see Gaps).

### Gaps
- No primary Rücker blog post on sagas or compensation for C8 was retrieved. Only talk slides and repositories. His blog is at https://blog.bernd-ruecker.com/ if needed.
- C8 escalation events and timer events, and C8 process instance cancellation semantics (whether termination skips compensation), were not fetched. The cancellation inference above should be checked against https://docs.camunda.io/docs/components/concepts/process-instance-creation/ and the Orchestration Cluster REST API "cancel process instance" endpoint.
- No microservices.io saga page was fetched this session. The canonical page is https://microservices.io/patterns/data/saga.html, a pattern catalog, [Community/opinion].

---

## 3. Audit trail and history for users and auditors, and consistency between the app DB and the engine

### Takeaway
Both engines keep execution history, but it is retention-bound and operational.
- **C7:** history levels plus history cleanup with a **mandatory TTL**. The user operation log is kept only at FULL.
- **C8:** exporters write to **secondary storage** (Elasticsearch/OpenSearch, or RDBMS as a first-class option since **8.9**). Retention is per secondary-storage policy. C8 **8.9** added a **user operations audit log**, viewed in Operate, Tasklist, and Admin, with a REST search endpoint.

None of these records *business* facts such as "who submitted which payload version for step 2". For users and auditors, keep a **business audit/event table in the app DB**, correlated by process instance key. Make it consistent with the engine using a **transactional outbox** or Spring Modulith's event publication registry, plus idempotent workers. C8 offers no shared transaction.

### Cited findings

**Camunda 7 history**
- [Official docs/spec] The C7 History Event Stream records audit info about process instances, activity instances, and variables into a separate history DB. It is queried via `HistoryService`. The default `DbHistoryEventHandler` can be replaced with custom storage. — [C7 History (7.24)](https://docs.camunda.org/manual/latest/user-guide/process-engine/history/)
- [Official docs/spec] C7 history levels:
  - **NONE**: nothing.
  - **ACTIVITY**: process, activity, and task instance events.
  - **AUDIT** (default): adds variable create, update, and delete, but "only the last value of a process variable will be available".
  - **FULL**: adds form properties, **user operation log**, incidents, job logs, decision evaluations, batches, identity links, and external task logs, plus intermediate variable values.

  Cockpit "works best with History Level set to `FULL`". — [C7 History configuration](https://docs.camunda.org/manual/latest/user-guide/process-engine/history/history-configuration/)
- [Official docs/spec] C7 history cleanup:
  - **Strategies.** Removal-time-based is the default and recommended, but TTL changes apply only to future data. End-time-based applies TTL changes to existing data but is slower.
  - **TTL.** "The history time to live is mandatory". Deployments with a null TTL are blocked unless `enforceHistoryTimeToLive` is disabled.
  - **Scheduling.** "By default, no cleanup window is configured … history cleanup is not performed automatically."
  - **Scope.** Cleanup removes all dependent history of an instance. Historic job logs stay indefinitely unless configured.
  - **Risk.** With start-based removal time, history can be removed before the instance finishes.

  — [C7 History cleanup](https://docs.camunda.org/manual/latest/user-guide/process-engine/history/history-cleanup/)

**Camunda 8 history and audit**
- [Official docs/spec] C8 **8.9** (released 14 Apr 2026) introduces "relational databases as first-class secondary storage options for the Orchestration Cluster". Supported databases: H2 (dev/test), PostgreSQL, Oracle, MariaDB, MySQL, Microsoft SQL Server, and Amazon Aurora PostgreSQL. SQL and Liquibase scripts ship with the distribution. The Helm chart no longer defaults to Elasticsearch: `orchestration.data.secondaryStorage.type` must be set. Recommended versions are Elasticsearch 9.2+ and OpenSearch 3.4+. A History Data Migrator moves C7 audit trail data into C8 when RDBMS is the secondary storage. — [What's new in Camunda 8.9](https://docs.camunda.io/docs/reference/announcements-release-notes/890/whats-new-in-89/); [8.9 release notes](https://docs.camunda.io/docs/reference/announcements-release-notes/890/890-release-notes/)
- [Official docs/spec] **User operations audit log** (new in 8.9):
  - It records "who performed an operation (a user, client, or AI agent)", when, and on which entities.
  - "By default, only user operations are tracked, not client operations." It is enabled by default, with about "a 3.5% increase in disk usage".
  - It is viewed in Operate ("Audit operations"), Tasklist ("Audit task history"), and Admin. It is queryable via the REST "search audit logs" endpoint.
  - The SaaS configuration is available for 8.9+ clusters.

  — [C8 Audit log overview](https://docs.camunda.io/docs/components/audit-log/overview/); [Recorded operations](https://docs.camunda.io/docs/components/audit-log/overview/recorded-operations/); [Configure audit log (SaaS)](https://docs.camunda.io/docs/components/console/manage-clusters/configure-audit-log/); [Configure audit log (Self-Managed)](https://docs.camunda.io/docs/self-managed/concepts/audit-log/configure-audit-log/); [Operate: audit operations](https://docs.camunda.io/docs/components/operate/userguide/audit-operations)
- [Official docs/spec] Disabling client-operation tracking does not purge existing audit data. It is "cleaned up according to the secondary storage retention settings". From 8.9, Elasticsearch/OpenSearch retention is hierarchy-aware for process-instance data. A flag restores the per-instance behavior of 8.8 and earlier. One 8.9 page says to enable `archiveByIdEnabled` only on 8.9.10+, because of a multi-shard archiving bug in earlier patches. These details come from search-result snippets of the pages below. The full pages were not read. — [C8 Data retention (Orchestration Cluster)](https://docs.camunda.io/docs/self-managed/components/orchestration-cluster/core-settings/concepts/data-retention/); [Configure data retention (Helm)](https://docs.camunda.io/docs/self-managed/deployment/helm/configure/data-retention/)
- [Official docs/spec] 8.9 support: end of standard maintenance is 13 Oct 2027 per the release notes. The announcements page says 12 Oct 2027, so the two pages disagree by a day. — [8.9 release notes](https://docs.camunda.io/docs/reference/announcements-release-notes/890/890-release-notes/)

**Consistency between the app DB and the engine (dual write)**
- [Official docs/spec] "there cannot be a joined technical transaction" between worker and engine in C8. Camunda describes the job handler as at-least-once and lists three idempotency strategies:
  - natural, e.g. `confirmCustomer()`
  - business key, e.g. `createCustomer(email)`
  - custom unique ID, e.g. `charge(transactionId, amount)`

  "Whatever strategy you use, make sure that you've considered idempotency consciously." — [C8 Best Practices](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- [Community/opinion: pattern catalog] Transactional outbox:
  - Store the message "in the database as part of the transaction that updates the business entities". A relay forwards it, by polling publisher or transaction log tailing (e.g., Debezium).
  - "Messages are guaranteed to be sent if and only if the database transaction commits".
  - The relay "might publish a message more than once", so "a message consumer must be idempotent".

  — [microservices.io: Transactional Outbox](https://microservices.io/patterns/data/transactional-outbox.html)
- [Official docs/spec] Spring Modulith 2.2.0 Event Publication Registry:
  - It writes publication-log entries for each `@TransactionalEventListener` "as part of the original business transaction". It marks them completed when the listener succeeds and leaves them for retry on failure.
  - Lifecycle states: `PUBLISHED`, `PROCESSING`, `COMPLETED`, `FAILED`, `RESUBMITTED`, `ABANDONED` (2.2).
  - Restart and resubmission: `spring.modulith.events.republish-outstanding-events-on-restart` is off by default. Programmatic resubmission goes through `IncompleteEventPublications` and `FailedEventPublications`.
  - Staleness monitor: `spring.modulith.events.staleness.*`. Abandon after N attempts: `spring.modulith.events.resubmission.abandon-after-attempts`.
  - `spring.modulith.events.completion-mode`: `UPDATE` (default, purge yourself), `DELETE`, or `ARCHIVE`.
  - Externalization to Kafka, AMQP, or JMS via `@Externalized`. `externalization.mode=outbox` delegates to Namastack Outbox or JobRunr (2.1+). The docs note that native externalization "lacks critical features developers might expect from actual outbox pattern implementations".
  - Backends: JPA, JDBC, MongoDB, Neo4j.

  — [Spring Modulith reference: Events](https://docs.spring.io/spring-modulith/reference/events.html)

### Inferences
- **Do not use the engine as the business audit trail.**
  - **Retention.** C7 requires a TTL, and C8 retention is bounded by secondary-storage policy. This is set for operational needs and is easy to shorten.
  - **Variable history.** C7 AUDIT keeps only the last variable value.
  - **What C8 logs.** The C8 audit log tracks *user operations on engine entities* (cancel, modify, resolve incident, task actions). It does not track the domain payload or business meaning. By default it does not track client (API) operations, which is how a backend calls the engine.
  - **Access model.** Auditors would need Operate, Tasklist, or Admin access, or direct engine API access.

  Use the engine history and audit log as a **supporting** operational record for "who resolved an incident or cancelled an instance".
- **Recommended business audit model** (app DB, append-only): `workflow_event(id, workflow_id, process_instance_key, step, event_type [STARTED|STEP_SUBMITTED|STEP_AMENDED|CONFIRMED|REJECTED|CANCELLED|COMPENSATED|INCIDENT_OPENED|INCIDENT_RESOLVED], actor, occurred_at, payload_version, payload_hash or payload snapshot, idempotency_key, correlation_id/trace_id)`. Expose it as `GET /workflows/{id}/history` for end users (filtered) and as an export for auditors. Store the payload version per step so amendments before confirm stay traceable.
- **Write path (C8).** In one local DB transaction: persist the step payload, append the audit event, and write an outbox or event-publication entry. After commit, a relay or listener calls Zeebe: publish a message or complete a job, using a deterministic message ID or correlation key so retries do not cause duplicate effects. Engine-side outcomes (job completed, BPMN error, incident) come back via workers that write to the app DB idempotently, keyed by job key or event ID. Spring Modulith's registry fits a Spring Boot app with little extra code. Use Debezium log tailing when throughput or multiple consumers justify it.
- **Write path (C7 embedded).** Engine and app can share one Spring-managed transaction, so the dual-write problem mostly goes away for synchronous segments. It comes back at async continuations and with external tasks. Keep the same business audit table anyway, for portability to C8. C7 is at end of life per its docs banner.
- **Incident visibility.** Because incidents live in the engine, consider an incident worker or exporter, or a periodic Operate/REST search, that appends `INCIDENT_OPENED` and `INCIDENT_RESOLVED` to the business audit table. The API status can then show `NEEDS_ATTENTION` without querying Operate on each request.

### Gaps
- Exact audit log REST endpoint paths and parameters, the full "recorded operations" list, and audit-log-specific retention defaults were not read in full.
- C8 exporter details (Elasticsearch, OpenSearch, and RDBMS exporters, and custom exporters for streaming history to the app or a data lake) were not fetched. See https://docs.camunda.io/docs/self-managed/components/orchestration-cluster/zeebe/exporters/ (path unverified).
- C7 user operation log cleanup and `HistoryService` query specifics were not covered on the pages read.
- No Camunda official page or vendor blog was found that recommends the transactional outbox, Spring Modulith, or Debezium with Zeebe. Their combination here is my inference. Camunda's documented position stops at "no joined transaction" plus idempotency and eventual consistency.
- Debezium outbox event router docs were not fetched (https://debezium.io/documentation/reference/transformations/outbox-event-router.html).
