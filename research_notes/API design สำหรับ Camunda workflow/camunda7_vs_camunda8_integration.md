# Camunda 7 vs Camunda 8 behind a business REST API (start → submit step N → confirm): sync vs async and Camunda-recommended patterns

Status: researched 2026-12-15. Labels: **[Official docs]** = docs.camunda.io / docs.camunda.org; **[Vendor blog]** = camunda.com blog (Camunda staff); **[Community/opinion]** = forum, third-party sites. "Inferences" are the researcher's own reasoning, not Camunda statements.

---

## Q1. Product status as of December 2026 (C8 version, APIs, Spring starter, deprecations; C7 EOL and migration)

### Takeaway
The current Camunda 8 release is **8.10** (released 13 Oct 2026, maintained until 11 Apr 2028). It has **removed** the legacy Tasklist and Operate component APIs. Integration now goes through the single **Orchestration Cluster REST API v2**, using the `camunda-spring-boot-starter` (Camunda Java Client, REST by default) and `@JobWorker`. Camunda 7 CE ended with **7.24** (14 Oct 2025) and gets no more patches. C7 Enterprise is supported until **April 2030**.

### Cited Findings
**Camunda 8**
- 8.10 minor release date is **13 October 2026**, and standard maintenance ends **11 April 2028** [Official docs] — [8.10 announcements](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/8100-announcements/)
- The docs version selector shows **8.11 as "unreleased"** in Dec 2026, so 8.10 is the current GA [Official docs] — [Process instance creation (8.10)](https://docs.camunda.io/docs/components/concepts/process-instance-creation/)
- 8.10 "removes the legacy component APIs and related features that were deprecated in 8.8". This removes the **Operate API**, the **Tasklist API**, Tasklist V1 mode, and Tasklist-V1-dependent features (user task access restrictions, public start forms). Camunda's replacement instruction: "Use the Orchestration Cluster REST API instead of the removed Operate API and Tasklist API" [Official docs] — [8.10 announcements](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/8100-announcements/); [What's new in 8.10](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/whats-new-in-810/)
- 8.10 also removes **Zeebe Process Test** ("Use Camunda Process Test instead") [Official docs] — [8.10 announcements](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/8100-announcements/)
- Other 8.10 API-relevant breaking changes:
  - `JobIntent.COMPLETED` no longer carries variables by default.
  - `POST /v2/message-subscriptions/search` now also returns start-event subscriptions.
  - Malformed decision keys now return 400 instead of 404.

  [Official docs] — [8.10 announcements](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/8100-announcements/)
- The Orchestration Cluster REST API is versioned **`v2`**. It is covered by SemVer stability guarantees "except for clearly marked alpha endpoints", and it covers starting and querying process instances, completing user tasks, resolving incidents, and so on [Official docs] — [Orchestration Cluster REST API overview](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/orchestration-cluster-api-rest-overview/)
- gRPC (Zeebe API) still exists alongside REST. Camunda provides a "Choose between REST and gRPC" guide, and in 8.10 REST and gRPC are exposed per Physical Tenant [Official docs] — [REST API overview](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/orchestration-cluster-api-rest-overview/); [What's new in 8.10](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/whats-new-in-810/)
- 8.8 merged Zeebe, Operate, Tasklist, Identity and the APIs into one **Orchestration Cluster**. The blog says it offers "a single consistent interface" for process execution, user tasks and monitoring, and that legacy Zeebe/Operate/Tasklist images are deprecated for Self-Managed [Vendor blog, Joyce Johnson, 18 Nov 2025] — [What's different in the Orchestration Cluster in 8.8](https://camunda.com/blog/2025/11/whats-different-orchestration-cluster-camunda-88/)
- **Spring Boot starter (8.10):**
  - The artifact is `camunda-spring-boot-starter` 8.10.x on JDK 17+. The default artifact bundles **Spring Boot 4.1.x** and is compatible with 4.2.x. `camunda-spring-boot-3-starter` (Spring Boot 3.5.x) is available for apps not ready to upgrade.
  - The starter "replaces the Spring Zeebe SDK as of 8.8" and uses the **Camunda Java Client**. Properties moved to `camunda.client.*`.
  - "REST is the default protocol (gRPC is configurable)".
  - `@JobWorker` uses the method name as the job type by default. `@Variable` fetches only the named variables. `@Deployment` deploys BPMN on startup. `CamundaClient` is the injectable client.

  [Official docs] — [Spring Boot starter getting started](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/)
- The same page says the Spring Zeebe SDK is deprecated and "will be removed in 8.10" (migrate before upgrading). However, the 8.10 announcements page says Camunda clients (Java client, Spring SDK, Node.js SDK) are forward-compatible with the Orchestration Cluster and does not list a Spring Zeebe SDK removal. **These two pages do not match.** [Official docs] — [Starter getting started](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/) vs [8.10 announcements](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/8100-announcements/)
- The v2 API supports **only Camunda user tasks** (not job-based user tasks). This is stated in the 8.7 migration guide [Official docs] — [Migrate to the Camunda 8 API (8.7)](https://docs.camunda.io/docs/8.7/apis-tools/migration-manuals/migrate-to-camunda-api). A forum reply says job-worker-based user tasks are deprecated [Community/opinion] — [forum thread](https://forum.camunda.io/t/why-camundaclient-newcompleteusertaskcommand-is-requesting-v2-user-tasks-taskid-completion/64740)

**Camunda 7**
- **Community Edition:** the final release is **7.24**, released 14 Oct 2025. After the EoL date there are no more releases, security patches included [Vendor blog] — [Camunda 7 Enterprise EoL extension](https://camunda.com/blog/2025/02/camunda-7-enterprise-end-of-life-extension/); [Camunda 7 EoL page](https://camunda.com/?p=48469)
- **Enterprise Edition:** EoL was extended from April 2027 to **April 2030** (blog date: 9 April 2030). 7.24 is designated LTS, and Enterprise gets patch releases every April and October until then [Vendor blog] — [Camunda 7 Enterprise EoL extension](https://camunda.com/blog/2025/02/camunda-7-enterprise-end-of-life-extension/); [Support announcements](https://docs.camunda.org/enterprise/announcement)
- The C7 manual pages (7.24) themselves carry an end-of-life banner [Official docs] — [Transactions in processes (7.24)](https://docs.camunda.org/manual/latest/user-guide/process-engine/transactions-in-processes/)
- Migration strategy: Camunda publishes a C7→C8 migration strategy update [Vendor blog] — [Migrating solutions C7→C8 strategy update](https://camunda.com/blog/2025/02/migrating-solutions-camunda-7-camunda-8-strategy-update/)
- Community forks such as Operaton, CIB seven and OrqueIO exist for teams staying on C7-style engines [Community/opinion] — [wz-it comparison](https://wz-it.com/en/blog/camunda-7-end-of-life-operaton-cibseven-fluxnova-compared/)

### Inferences
- A new build in Dec 2026 should target C8 8.10 through REST v2 and the Spring Boot 4 starter. Any design that calls Tasklist v1 or Operate v1 endpoints (common in older blog samples) will not work on 8.10.
- A new C7 project in 2026 only makes sense with an Enterprise license (support ends 2030) or on a fork. CE 7.24 is unpatched.

### Gaps
- The exact 8.11 release date (expected around April 2027 if the 6-month cadence holds) was not verified.
- An extended C7 support option to 2032 is claimed only by a third party. Camunda says extended support goes through a CSM, and I found no official date.
- I found no official page with the precise deprecation and removal version for job-based user tasks.

---

## Q2. Modeling each "step": user task vs message/receive task vs state held in the app

### Takeaway
Camunda's Best Practices recommend these choices:
- Use a **user task** when the process *asks* a human to do something. Assign it to candidate groups, minimize the data sent with it, and complete it via the API.
- Use a **message (receive task or intermediate message catch event)** when the user or another system acts *on their own initiative*. Camunda explicitly says it is often better not to model a user task in that case.
- In both cases, keep business data in the app and pass only references.

### Cited Findings
**Routing events to processes** [Official docs] — [Routing events to processes](https://docs.camunda.io/docs/components/best-practices/development/routing-events-to-processes/)
- Use a none start event for a single entry point. Use message start events for several entry points. Message names for start events should be unique engine-wide.
- Use message intermediate catch events or receive tasks to make an instance wait for a specific message. Use boundary message events for optional or interrupting messages.
- A human trigger on the user's own initiative: "it is often the better choice not to model a user task". Instead, wait for a message that the user's action sends, for example a "Paid" button in a custom UI, which your code correlates.
- External events enter through *your* endpoint (REST, AMQP, Kafka consumer, …), which then calls the Camunda API.
- When starting by message, "you cannot influence the version of the process definition used".

**Message semantics in C8 (8.10)** [Official docs] — [Messages concept](https://docs.camunda.io/docs/components/concepts/messages/)
- **Publish** (`POST /v2/messages/publication`) is fire-and-forget: "you do not know if the correlation is a success". It supports buffering via TTL. If no subscription opens within the TTL, the message is discarded. TTL = 0 disables buffering.
- **Correlate** (`POST /v2/messages/correlation`) is synchronous: "If correlation is successful it will return the first process instance key the message correlated with". It "does not support message buffering". The message "is either immediately correlated, or not correlated at all". If a start event and a waiting instance both match, it prioritizes creating a new instance.
- A **message ID** gives deduplication while a message is buffered. A same name + correlation key + ID message is rejected. The check is disabled if no ID is set.
- A message correlates **once per BPMN process ID** (across versions). If several instances wait with the same name and key, which one receives it is non-deterministic. Camunda recommends unique correlation keys.
- Since 8.10, a **business ID** can be an extra correlation filter on top of name and key. For non-start events it cannot replace the correlation key.
- Message name and correlation key length is up to 32,768 characters on ES/OpenSearch and up to 256 on RDBMS.

**User tasks in C8** [Official docs]
- `POST /v2/user-tasks/{userTaskKey}/completion` completes a Camunda user task (with variables). The API reference labels it **"Strongly Consistent"** — [Complete user task](https://docs.camunda.io/docs/apis-tools/camunda-api-rest/specifications/complete-user-task)

**Understanding human task management (8.10)** [Official docs] — [Understanding human task management](https://docs.camunda.io/docs/components/best-practices/architecture/understanding-human-tasks-management/)
- Assign tasks to candidate groups and require claiming. Single assignees (for example from a variable) are fine when a specific person is needed.
- Camunda describes three task list options:
  - Camunda Tasklist: low effort, limited customization.
  - Custom task list via the Orchestration Cluster REST API: "maximally flexible" but needs extra work for querying, filtering, forms and authorization.
  - A third-party task list: needs synchronization.
- Transfer minimal business data: create tasks with the task ID plus references to domain objects. On completion, send back only Camunda-originated data the user changed. "Other changes should go directly to the affected systems".

**Camunda 7 equivalents** [Official docs]
- C7 message correlation uses `runtimeService.createMessageCorrelation("name")` with `.processInstanceBusinessKey(...)`, `.setVariable(...)`, `.localVariableEquals(...)`, ending in `correlateWithResult()` or `correlateAllWithResult()`. "Correlation is successful if a single matching entity exists". The **business key** is a first-class correlation filter — [C7 message events (7.24)](https://docs.camunda.org/manual/latest/reference/bpmn20/events/message-events/)
- In C7, user tasks, receive tasks and message events are all **wait states** (transaction boundaries) — [C7 transactions in processes](https://docs.camunda.org/manual/latest/user-guide/process-engine/transactions-in-processes/)

**Service integration patterns** [Vendor blog, Bernd Rücker, 21 May 2021] — [Service integration patterns with BPMN and Camunda Cloud](https://camunda.com/blog/2021/05/service-integration-patterns-with-bpmn-and-camunda-cloud/)
- Use the service task as the default for sync and async request/response. Use send tasks for fire-and-forget. Use receive tasks for incoming async messages.
- Trade-off: completing a service task or user task needs an *internal key* (job key or task key). Messages need you to manage correlation IDs, and because they are buffered "you will not get an exception right away if a message cannot be correlated".

### Inferences
**Mapping to "start → submit step N → confirm":**
- **Option (a), user task per step.**
  - When the process drives the user ("now fill step 2"), the API looks up the active user task for the instance and calls `/completion` with that step's data.
  - Pro: built-in assignment and claiming, and completion is strongly consistent.
  - Con: the API must first *find* the userTaskKey, and that search is eventually consistent (see Q3). In C7, `taskService.createTaskQuery().processInstanceBusinessKey(..)` is immediately consistent.
- **Option (b), message receive per step.**
  - When the user acts on their own schedule, or the API should address the instance by a business identifier rather than an internal key, use a receive task or catch event with correlation key = business id. Call **correlate** (not publish) so the API gets a synchronous success or failure and can return 409/422 when the instance is not in that step.
  - **publish** with TTL is better for system-to-system events where ordering races are possible.
- **Option (c), app owns step state.**
  - Each "submit step" is just an app DB write. The engine is signalled only at "confirm", via a message or by completing a single user task. Camunda's minimal-data advice supports keeping step data in the app.
  - This makes "submit step" a plain synchronous CRUD operation and pushes orchestration only to the parts that need it.

### Gaps
- I found no Camunda page that explicitly recommends one of (a), (b) or (c) for "multi-page form/wizard" flows. The guidance above is assembled from separate best-practice pages.
- The "Calling services/APIs" best-practice page was not fetched. The 2021 Rücker blog was used instead and may predate REST v2.
- I did not confirm the default message TTL when `timeToLive` is omitted, or the exact error body of `/v2/messages/correlation` on no match.

---

## Q3. Sync vs async: how a request travels from the business API into the engine and back

### Takeaway
- **C7 embedded:** an API call such as `taskService.complete` runs the engine **in the caller's thread and DB transaction** until every path reaches a wait state. The HTTP response can therefore reflect the new state, unless an `asyncBefore`/`asyncAfter` boundary hands the rest to the job executor.
- **C8:** the engine is always **remote**.
  - Commands (create, complete, correlate) are acknowledged by the broker.
  - Anything after that (service tasks via workers) happens asynchronously.
  - Read and search endpoints come from exported secondary storage and are **eventually consistent**, so read-after-write needs polling or a returned key and state.

### Cited Findings
**Camunda 7** [Official docs] — [Transactions in processes (7.24)](https://docs.camunda.org/manual/latest/user-guide/process-engine/transactions-in-processes/)
- The engine is passive and runs in the caller's thread ("borrowing the client thread"). On an external trigger it advances synchronously until each active path reaches a wait state, then returns control and potentially commits.
- Always-wait-states: Receive Task, User Task, Message/Timer/Signal events, the Event-Based Gateway, and External Tasks. Everything between two wait states is one atomic transaction.
- `camunda:asyncBefore` / `camunda:asyncAfter` create extra transaction boundaries. Continuations are "always executed by the Job Executor" in a background thread.
- On an unhandled exception the transaction rolls back to the last wait state. If it happens inside `startProcessInstanceByKey`, the instance "will not be saved to the database at all". Non-transactional side effects (remote calls, files) are **not** rolled back.
- Optimistic locking uses the `REV_` column and `OptimisticLockingException`. The job executor retries automatically; **API callers must decide whether to retry**. A typical trigger is completing the same task twice concurrently.

**Camunda 8**
- There is "no technical transaction spanning both components" (worker code and engine). ACID applies only inside each system, and cross-system consistency is a business-level concern (compensation) [Official docs] — [Dealing with problems and exceptions](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- The process advances only when "the workflow engine received the complete job request and committed it" [Official docs] — [same](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- **Create with result** (`awaitCompletion`) [Official docs] — [Process instance creation](https://docs.camunda.io/docs/components/concepts/process-instance-creation/); [Routing events](https://docs.camunda.io/docs/components/best-practices/development/routing-events-to-processes/)
  - "The response is sent when the process execution is complete." It is intended for short-running processes.
  - If the client loses the response (timeout, failover), the process may still complete, and "When the client resends the command, it creates a new process instance."
  - Camunda advises designing for failure states and retries.
- **Data consistency** [Official docs] — [REST data fetching](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/orchestration-cluster-api-rest-data-fetching/)
  - Endpoints are labeled strongly or eventually consistent.
  - Eventually consistent endpoints return data exported by the Camunda Exporter, which "may lag behind the real-time state".
  - A GET right after a create can return 404, and a search can return empty. Ignoring this causes "non-deterministic runtime behavior".
- 8.10 moved Get resource / Get resource content to secondary storage, so they are now eventually consistent [Official docs] — [8.10 migration guide](https://docs.camunda.io/docs/apis-tools/migration-manuals/)
- **SDK handling** [Official docs] — [TypeScript SDK eventual consistency](https://docs.camunda.io/docs/apis-tools/typescript/eventual-consistency/)
  - Reads take a `consistency` option. A wait > 0 polls every 500 ms until a result exists (search length > 0 or GET 200), otherwise it throws `EventualConsistencyTimeoutError`.
  - The page's prose and its examples disagree on the option name (`waitUpToMs` vs `waitForMs`).
  - Python, Go and Rust SDKs have equivalent pages; the Rust SDK "transparently retrying 404s" — [Rust SDK](https://docs.camunda.io/docs/next/apis-tools/rust-sdk/eventual-consistency/); [Python SDK](https://docs.camunda.io/docs/next/apis-tools/python-sdk/eventual-consistency/)
- **Conflicting wording:** the 8.8 vendor blog says "Zeebe uses an exporterless architecture, directly streaming data to Operate" [Vendor blog] — [What's different in 8.8](https://camunda.com/blog/2025/11/whats-different-orchestration-cluster-camunda-88/). The official data-fetching page still says the data is exported by the Camunda Exporter and can lag. Either way, the **official docs remain explicit that reads are eventually consistent**.
- Rücker's talks and slides show a hybrid pattern: return a synchronous result (HTTP 200) on the happy path, and switch to async (HTTP 202) when processing takes longer [Vendor talk/slides] — [3 common pitfalls in microservice integration](https://www.slideshare.net/BerndRuecker/3-common-pitfalls-in-microservice-integration). I only saw search snippets, not the full deck.

### Inferences
**One layer at a time, C7 embedded engine (Spring Boot):**
1. `POST /orders/{id}/steps/2` reaches the controller, which opens a `@Transactional` boundary.
2. The controller calls `taskService.complete(taskId, vars)`.
3. The engine runs synchronously in the same thread and DB transaction: gateways, script tasks and Java delegates, up to the next wait state (the step-3 user task, or the confirm receive task).
4. Commit.
5. The controller can now query `taskService` and return the *real* next step in the 200 response. This holds as long as no `asyncBefore` sits in between; if one does, the response reflects only the state up to that boundary.

**One layer at a time, C8:**
1. `POST /orders/{id}/steps/2` reaches the controller.
2. The controller calls `CamundaClient` (REST v2), either `completeUserTask(key, vars)` or `correlate message`.
3. The broker processes the command and replies (strongly consistent ack, plus an instance key for correlate).
4. The engine continues independently. Service tasks become jobs, which `@JobWorker`s pick up later on other threads or pods.
5. The controller returns immediately. The new "current step" may not yet be visible in search endpoints. Practical answers:
   - (i) return 202 plus a status URL, and let the client poll;
   - (ii) return 200 with the state the app itself knows (its own projection);
   - (iii) short-poll with the SDK consistency option inside the request, for small waits only;
   - (iv) `awaitCompletion` only for short end-to-end processes. It does not fit "wait for the next user task" because the call returns only at process *completion*.
- Implication for "confirm": if confirm triggers worker-driven side effects (payment, booking), C8 cannot return the final outcome synchronously except via `awaitCompletion` or app-side waiting. A 202 with a status resource, updated by a worker or the final step writing to the app DB, matches C8's model.

### Gaps
- I found no official Camunda page that prescribes "202 + polling" for business APIs. That pattern is inferred, plus Rücker slides seen only as snippets.
- I found no official typical exporter lag figure.
- I did not verify the server-side timeout or limit for `awaitCompletion` (REST `requestTimeout`) from the REST spec page.

---

## Q4. Workers: C8 job workers vs C7 external tasks vs Java delegates (timeouts, retries, idempotency)

### Takeaway
C8 job workers and C7 external tasks are conceptually the same pull-based model: fetch and lock with a timeout, complete or fail with retries. Both imply **at-least-once** execution, so workers must be **idempotent**. C7 Java delegates run inside the engine transaction instead.

### Cited Findings
- **Writing good workers (C8)** [Official docs] — [Writing good workers](https://docs.camunda.io/docs/components/best-practices/development/writing-good-workers/)
  - Zeebe is at-least-once: "Your workers must be idempotent". The page lists natural idempotency, business identifiers, or a unique transaction ID that the target system dedups.
  - Size the job timeout "against your worst-case handler duration, not the average".
  - The Java client's default thread pool is 1. Prefer virtual threads (Java 21+) for I/O-bound workers. Keep `maxJobsActive` below threads × (timeout / average duration).
  - `@JobWorker` from the Spring starter is the recommended Spring way.
  - Fetch only needed variables and don't send input variables back, because doing so can cause races on parallel paths.
- The C7 external task pattern is "conceptually similar" to C8 workers [Official docs] — [Dealing with problems and exceptions](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)
- **C7 external tasks (7.24)** [Official docs] — [External tasks](https://docs.camunda.org/manual/latest/user-guide/process-engine/external-tasks/)
  - Workers `fetchAndLock` by topic. If the lock expires without completion, another worker can fetch the task.
  - `handleFailure` sets retries and a timeout. "The process engine does not decrement retries itself"; retries = 0 creates an incident.
  - Long polling is supported.
  - By contrast, Java delegates and scripts run synchronously inside the engine (in the caller's or job executor's transaction).
- Service task is Camunda's default element for calling services; a send task is for fire-and-forget [Vendor blog] — [Service integration patterns](https://camunda.com/blog/2021/05/service-integration-patterns-with-bpmn-and-camunda-cloud/)

### Inferences
- In C7 with Java delegates, a "confirm" REST call can execute the side-effect delegate in the same request and fail the HTTP call on exception, with a full DB rollback. That changes in C8, and in C7 with external tasks: confirm only *triggers* the work, and failures surface later as retries or incidents.
- Error handling and compensation are covered by another researcher.

### Gaps
- The C7 external task page does not state "at-least-once" explicitly. The equivalence is inferred from lock-expiry behavior.

---

## Q5. Process variables vs business data in the app DB

### Takeaway
Camunda's official guidance is to keep the process context **lean**: store references (IDs) to data owned by a leading system. C8 has a hard **4 MB per-instance payload** limit and recommends ≤ ~1 MB.

### Cited Findings
- From the Handling data in processes best practice [Official docs] — [Handling data in processes](https://docs.camunda.io/docs/components/best-practices/development/handling-data-in-processes/):
  - Store "as few variables as possible". If a leading system holds the data, "store references only (e.g. ID's)".
  - Payload variables are fine for routing decisions, message-style integrations, or data with no other home.
  - For complex data, use entities in your own DB with the key as a variable ("externalized process context").
  - C7 values are not JSON and support different types than C8.
- From the Variables concept page (8.10) [Official docs] — [Variables](https://docs.camunda.io/docs/components/concepts/variables/):
  - "The payload of a process instance is limited to 4 MB" (including engine-internal data). About 1.5 MB is safe per command or event; stay at or under ~1 MB.
  - Values are JSON. Integers are 64-bit, and other numbers are IEEE-754 doubles (store high-precision money as strings).
  - "we don't recommend storing much data in your process context"
- Human tasks: send minimal data and references, and write other changes directly to the affected systems [Official docs] — [Understanding human task management](https://docs.camunda.io/docs/components/best-practices/architecture/understanding-human-tasks-management/)

### Inferences
- For "submit step with different data", store step payloads in the app DB keyed by business id. Pass the engine only what gateways need (for example `step2Approved=true`, `amountTier`). This fits both C7 and C8 and avoids the C8 4 MB cap and the double-precision issue for monetary values.

### Gaps
- I did not research C7 variable size limits (byte-array and serialization specifics).

---

## Q6. Reading status / allowed actions: query the engine vs keep a projection in the app

### Takeaway
C8 *can* list active user tasks and element instances via v2 search. Those reads are **eventually consistent**, so a status or "allowed next actions" view that must reflect a write the client just made is safer as an **app-side projection**, with the engine queried to cross-check. In C7 embedded, engine queries are transactionally consistent.

### Cited Findings
- C8 v2 search endpoints exist for process instances and user tasks (e.g. `GET /v2/user-tasks/:userTaskKey`, user-task and process-instance search). Eventually consistent endpoints may return 404 or empty right after a write [Official docs] — [REST data fetching](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/orchestration-cluster-api-rest-data-fetching/)
- 8.10 lets you search and filter process instances (and user tasks) by business ID [Official docs] — [What's new in 8.10](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/whats-new-in-810/)
- The custom task list path requires you to build querying, filtering and authorization yourself [Official docs] — [Understanding human task management](https://docs.camunda.io/docs/components/best-practices/architecture/understanding-human-tasks-management/)
- In C7, the engine runs within the caller's transaction, so a task query after `complete()` in the same or a subsequent request sees committed state [Official docs] — [C7 transactions](https://docs.camunda.org/manual/latest/user-guide/process-engine/transactions-in-processes/)

### Inferences
- **Engine as source of "allowed actions" (query active user task or element ID):**
  - Pro: there is no duplicated state, and the BPMN is the single truth.
  - Con in C8: read-after-write lag, an extra network hop per request, coupling the API contract to BPMN element IDs, and queries against secondary storage under load.
- **App projection** (status column updated by the API on each successful command, and/or by workers or execution listeners at milestones):
  - Pro: immediate consistency for the client, and the API controls the vocabulary.
  - Con: drift risk. Mitigate by treating the engine command result (correlate success, or 404/409 on complete) as the guard, and updating the projection only after the command succeeds.
- The completion and correlation commands are the real guard: invalid transitions fail at the engine regardless of what the projection says.

### Gaps
- I found no Camunda best-practice page that explicitly compares "query engine for status" with "app-side status projection".

---

## Q7. Business key / idempotent process start

### Takeaway
- **C7** has a first-class **business key**, usable in start and correlation, but it is *not unique* by default.
- **C8** has had a **business ID** since **8.9**. It is optional, ≤ 256 characters, set at creation, inherited by call activities, and searchable and usable as a correlation filter in 8.10. With opt-in **uniqueness control**, a second start with the same business ID while an active root instance exists is rejected with **409 ALREADY_EXISTS**. That is Camunda's closest built-in tool for idempotent start, but it is not documented as full idempotency.

### Cited Findings
- From the Process instance creation page (8.10) [Official docs] — [Process instance creation](https://docs.camunda.io/docs/components/concepts/process-instance-creation/):
  - The business ID is "Available since 8.9" and "does not need to be unique unless uniqueness control is enabled".
  - Enable uniqueness in Hub cluster settings (SaaS) or with `camunda.process-instance-creation.business-id-uniqueness-enabled` (Self-Managed).
  - Duplicate active **root** instances of the same process definition and tenant are rejected with `ALREADY_EXISTS` / HTTP 409. Once the instance completes or terminates, the ID can be reused.
  - Resending a plain create "creates a new process instance".
- An assign-business-ID endpoint for running instances was added in 8.10. It works only when uniqueness is disabled, and returns 409 otherwise [Official docs] — [Assign process instance business id](https://docs.camunda.io/docs/next/apis-tools/orchestration-cluster-api-rest/specifications/assign-process-instance-business-id/); [What's new in 8.10](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/whats-new-in-810/)
- Message start + message ID dedup is an alternative, but only while the message is buffered (TTL > 0) [Official docs] — [Messages](https://docs.camunda.io/docs/components/concepts/messages/)
- Older forum posts say C8 lacks business-key uniqueness and that idempotency must be handled in the app. These posts are **outdated** for 8.9+ [Community/opinion] — [forum: C8 missing business key](https://forum.camunda.io/t/is-camunda-platform-8-missing-the-bussiness-key-because-im-not-sure-how-to-efficiently-handle-duplicate-records-in-camunda-platform-8/37581)
- C7 business key: `processInstanceBusinessKey(...)` on correlation and start messages [Official docs] — [C7 message events](https://docs.camunda.org/manual/latest/reference/bpmn20/events/message-events/)

### Inferences
- For the "start" API on C8 8.10:
  - Set `businessId` = the business application id and enable uniqueness.
  - Map 409 to "already started": return the existing instance by searching by business ID (eventually consistent) or from the app's own record.
- Also persist the instance key in the app DB in the same request (create the app row first with an idempotency key, then start the process, then store the key). Uniqueness only covers *active* instances, so a retry after completion would start a new one.
- In C7, enforce uniqueness yourself, for example with a unique DB constraint in the app or a lookup by business key inside the same transaction.

### Gaps
- I did not verify whether uniqueness enforcement is atomic under concurrent creates across partitions. The docs only state the rejection rule.
- I did not check whether business ID is available in gRPC vs REST, or the Java client method name.
