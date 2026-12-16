# Spring Boot 4.x modeling of a multi-step, status-driven workflow API fronting Camunda

Scope: Spring Boot 4.1.x / Spring Framework 7.1 / Java 21, fronting Camunda 8 (primary) with Camunda 7 notes. Flow: start process → submit step N with step-specific payload → final confirm → read status + allowed actions.
Labels: **[Official docs]** = Spring/Camunda/IETF/springdoc primary docs; **[Vendor blog/example]** = Spring/Camunda blog or vendor-authored article; **[Community/opinion]** = third-party repos, forums, Medium/DEV/DZone.
Research date: 2026-12-15. Fetched pages showed: Spring Framework 7.1.0 reference, Spring HATEOAS 3.1.2 reference, Spring Modulith 2.2.0 reference, Camunda 8.10 docs, Camunda 7.24 docs, springdoc-openapi 3.3.0.

---

## 1. Layering: controller → application service (use case per action) → aggregate (status + version) → workflow port/adapter

### Takeaway
No official Spring or Camunda doc prescribes a ports-and-adapters layout. Camunda's official best practice frames the engine as **a remote system, like a database**, reached through "glue code" (client calls + job workers). Hexagonal/clean-architecture layouts for Camunda come only from community repos. The proposed 4-layer structure fits that framing, but it is an inference, not vendor guidance.

### Cited Findings
- [Official docs] Camunda's best-practice page says the workflow engine is "a remote system for your applications, just like a database", and the client connects over gRPC or REST. — [Camunda: Connecting the workflow engine with your world](https://docs.camunda.io/docs/components/best-practices/development/connecting-the-workflow-engine-with-your-world/)
- [Official docs] The same page names the integration points: applications start process instances, correlate messages and deploy definitions. Service tasks are handled by job workers. Its REST example is a controller endpoint that starts a process instance. Glue code lives in your application, and workers start with it. Its advice: "prefer custom glue code whenever you don't have a good reason to go with an existing connector." The page does **not** describe ports/adapters, although its example code has adapter classes. — [same page](https://docs.camunda.io/docs/components/best-practices/development/connecting-the-workflow-engine-with-your-world/)
- [Vendor blog/example] Bernd Ruecker (Camunda) says "the two most important API calls are to start new process instances and to correlate messages to a process instance". He also warns that engine-internal IDs are only unique within one engine. — [DEV: Drafting your Camunda Cloud architecture, part 1](https://dev.to/camunda/drafting-your-camunda-cloud-architecture-connecting-the-workflow-engine-with-your-world-5110)
- [Official docs] The best-practices index presents these as guidance, not rules. — [Camunda Best Practices overview](https://docs.camunda.io/docs/components/best-practices/best-practices-overview/)
- [Community/opinion] Luc Weinbrecht's repo combines DDD and clean architecture with Camunda. It argues that ports and adapters ease a move from C7 to C8 without touching domain code. — [lwluc/camunda-ddd-and-clean-architecture](https://github.com/lwluc/camunda-ddd-and-clean-architecture)
- [Community/opinion] The bpm-crafters "process-engine-api" defines an engine-neutral API, with adapter modules for Camunda 7, Camunda 8 and CIB seven. It describes itself in clean-architecture terms. — [bpm-crafters process-engine-api: clean architecture](https://bpm-crafters.github.io/process-engine-api-docs/stable/introduction/clean-architecture.html)
- [Community/opinion] Miragon's hexagonal template ships separate example apps for C7 and C8. — [Miragon/miranum-connect-hexagonal-template](https://www.github.com/Miragon/miranum-connect-hexagonal-template)
- [Community/opinion] A Medium post describes "use case-driven workflow" with Clean Architecture on Camunda 8. — [gushakov on Medium](https://medium.com/@gushakov/af8733ec0024)

### Inferences
- Reference package structure (inference, not from any official source):
  ```
  com.example.application/            // one package per bounded context
    api/                               // @RestController, request/response DTOs, HATEOAS assemblers, @RestControllerAdvice
      ApplicationController            // POST /applications, PUT /applications/{id}/steps/{step}, POST /applications/{id}/confirm, GET /applications/{id}
      dto/ StartRequest, Step1Request, Step2Request, ConfirmRequest, ApplicationView
      ApplicationModelAssembler        // builds links/affordances from aggregate.allowedActions()
    usecase/                           // application services: one class or method per action, @Transactional boundary
      StartApplication, SubmitStep, ConfirmApplication, GetApplication
    domain/                            // pure Java: aggregate, enums, transition table, domain events (no Spring/Camunda imports)
      Application (aggregate: id, status, @Version version, stepData), ApplicationStatus, Action, Transitions
    port/                              // interfaces the use cases depend on
      WorkflowPort                     // startProcess(businessKey, vars), signalStepCompleted(...), confirm(...)
      ApplicationRepository            // Spring Data interface can double as port
    adapter/
      camunda/                         // CamundaClient-based WorkflowPort impl + @JobWorker classes (inbound from engine)
      persistence/                     // JPA entities/repositories if separate from domain
  ```
- Keep a business key (your aggregate ID) as the Camunda correlation key and process variable. Treat engine keys (processInstanceKey, userTaskKey) as adapter-internal data stored on the aggregate. This follows Ruecker's warning about internal IDs.
- `@JobWorker` classes are inbound adapters: the engine calls your app. They should call the same use-case services as the REST controller, so both entry points run the same state transitions.

### Gaps
- No official Camunda 8 page with a hexagonal/ports-and-adapters reference app was found. The Camunda "Writing good workers" and "Service integration patterns" pages were not fetched in this pass.
- No Spring reference doc prescribes this layering. Spring Modulith (section 7) gives module boundaries, not intra-module layers.

---

## 2. Domain state machine: enum + transition table vs Spring Statemachine vs Camunda as sole source of state

### Takeaway
**Spring Statemachine is officially no longer maintained** (README, linked to the April 2025 Spring commercial announcement). Do not adopt it for a new Boot 4.1 project. The realistic options are (a) an explicit enum plus a transition table in the aggregate, with `allowedActions()` derived from it, or (b) Camunda as the only source of state (querying user tasks/instances to compute actions). Option (b) couples every read to the engine's eventually consistent query API. Option (a), with Camunda driving the long-running orchestration, is the common pragmatic split (inference).

### Cited Findings
- [Official docs] The spring-statemachine GitHub README says "Spring Statemachine is no longer maintained" and links to the 2025-04-21 announcement. The repo's Releases section is empty. — [spring-projects/spring-statemachine](https://github.com/spring-projects/spring-statemachine); [Spring blog announcement, 2025-04-21](https://spring.io/blog/2025/04/21/spring-cloud-data-flow-commercial)
- [Community/opinion] Aggregators report the last core release on Maven Central as Jun 29, 2025 and the last push as 2025-04-23. The docs index also lists 4.0.x directories with 2026 dates, which conflicts with this. Unverified. — [mvnrepository group badge](https://badges.mvnrepository.com/artifact/org.springframework.statemachine); [ecosyste.ms](https://awesome.ecosyste.ms/projects/github.com%2Fspring-projects%2Fspring-statemachine); [docs index](https://docs.spring.io/spring-statemachine/docs/)
- [Official docs] Camunda's model: the engine owns process state, and your app talks to it through commands (start, correlate, complete user task) and job workers. — [Camunda: Connecting the workflow engine with your world](https://docs.camunda.io/docs/components/best-practices/development/connecting-the-workflow-engine-with-your-world/)
- [Official docs] Spring HATEOAS docs say to "inject any services needed to conditionally add other links (e.g. `cancel`, `amend`) that are driven by state". In other words, state-driven links are the app's job. — [Spring HATEOAS reference](https://docs.spring.io/spring-hateoas/docs/current/reference/html/)

### Inferences
- Trade-offs (own analysis):
  - **Enum + transition table in the aggregate.** Pros: synchronous, testable without the engine, `allowedActions` computable with no remote call, works with `@Version`/ETag. Cons: duplicates part of the BPMN flow, so the two can drift. Mitigate this with Camunda Process Test scenarios that assert aggregate status and BPMN position together.
  - **Spring Statemachine.** Unmaintained, so it carries upgrade risk on Boot 4 / Jackson 3. Avoid it.
  - **Camunda as the only source.** No duplication, but every GET hits the Camunda search API. Search results are eventually consistent (exporter-based in C8), so a GET right after a POST may show stale "allowed actions". Correlation alone gives no version for optimistic locking.
- Recommended shape (inference):
  ```java
  public enum Status { DRAFT, STEP1_DONE, STEP2_DONE, AWAITING_CONFIRM, CONFIRMED, REJECTED }
  public enum Action { SUBMIT_STEP1, SUBMIT_STEP2, CONFIRM, CANCEL }

  final class Transitions {
    private static final Map<Status, Map<Action, Status>> TABLE = Map.of(
      Status.DRAFT,            Map.of(Action.SUBMIT_STEP1, Status.STEP1_DONE, Action.CANCEL, Status.REJECTED),
      Status.STEP1_DONE,       Map.of(Action.SUBMIT_STEP2, Status.AWAITING_CONFIRM, Action.CANCEL, Status.REJECTED),
      Status.AWAITING_CONFIRM, Map.of(Action.CONFIRM, Status.CONFIRMED, Action.CANCEL, Status.REJECTED));
    static Set<Action> allowed(Status s) { return TABLE.getOrDefault(s, Map.of()).keySet(); }
    static Status next(Status s, Action a) {
      var to = TABLE.getOrDefault(s, Map.of()).get(a);
      if (to == null) throw new IllegalTransitionException(s, a);   // → 409 ProblemDetail
      return to;
    }
  }
  ```
  The aggregate exposes `Set<Action> allowedActions()`. Add role or business guards there too, not only status. The HATEOAS assembler maps each allowed action to a link or affordance, and the response can also carry a plain `allowedActions` array for non-HATEOAS clients.
- Hybrid rule (inference): the aggregate status is the API-facing "business status". Camunda decides what happens next (timers, gateways, parallel work) and pushes outcomes back to the aggregate through job workers. A step submit command is accepted only if the aggregate allows it **and** the engine-side correlation/user-task completion succeeds.

### Gaps
- The text of the 2025-04-21 announcement as it applies to Statemachine (reason, successor recommendation) was not read. Only the README pointer was confirmed.
- No official Camunda doc compares an app-side state machine with an engine-only state model.

---

## 3. Spring HATEOAS: RepresentationModel, EntityModel, conditional links, affordances, HAL-FORMS, Boot 4 support

### Takeaway
Spring HATEOAS 3.x is the Boot 4 line. The fetched reference is 3.1.2 (2026-08-21), and Boot 4.1 release highlights list HATEOAS 3.1.0. HATEOAS requires Jackson 3 under Boot 4. Affordances (`.andAffordance(afford(methodOn(...)))` or the `Affordances` builder) render as HAL-FORMS `_templates`, with field constraints taken from Bean Validation annotations. This maps neatly onto "allowed actions + per-step payload schema".

### Cited Findings
- [Official docs] The reference header shows version 3.1.2, dated 2026-08-21. — [Spring HATEOAS reference (current)](https://docs.spring.io/spring-hateoas/docs/current/reference/html/)
- [Official docs] Representation models: subclass `RepresentationModel<T>` (self-typed) or wrap with `EntityModel.of(entity)`. `add(...)` returns the instance for chaining. — [same](https://docs.spring.io/spring-hateoas/docs/current/reference/html/)
- [Official docs] Affordances on a link: `.andAffordance(afford(methodOn(controllerClass).updateEmployee(null, id)))`. Manual builder: `Affordances.of(link).afford(HttpMethod.POST).withInputAndOutput(Employee.class).withName("createEmployee").andAfford(...)...toLink()`. — [same](https://docs.spring.io/spring-hateoas/docs/current/reference/html/)
- [Official docs] HAL-FORMS is enabled with `@EnableHypermediaSupport(type = HypermediaType.HAL_FORMS)`, media type `application/prs.hal-forms+json`. Affordances render as `_templates`: the sole template is `default`, others are named after the method. Template attributes are `method`, `title`, `contentType`, `target`, `properties`. — [same](https://docs.spring.io/spring-hateoas/docs/current/reference/html/)
- [Official docs] HAL-FORMS property metadata comes from Bean Validation: `@NotNull`→`required`, `@Pattern`→`regex`, `@Size/@Min/@Max/@DecimalMin`→`min/max`, `@Email`→`type: email`. Also `@InputType` and `@JsonProperty(Access.READ_ONLY)`. Options come via `HalFormsOptions.inline/remote`, patterns via `HalFormsConfiguration.registerPatternFor`, and i18n via the `rest-messages` bundle. — [same](https://docs.spring.io/spring-hateoas/docs/current/reference/html/)
- [Official docs] Conditional links: the docs say to inject services "to conditionally add other links (e.g. `cancel`, `amend`) that are driven by state". The fetched portion showed no dedicated `addIf` API. — [same](https://docs.spring.io/spring-hateoas/docs/current/reference/html/)
- [Vendor blog/example] Spring blog (2026-06-08): Spring HATEOAS 3.1 GA released, with CVE fixes CVE-2026-41006 (Collection+JSON/UBER deserializers ignoring Jackson config) and CVE-2026-41007 (unbounded caching → heap exhaustion). The 3.0.x patch number conflicts: the post URL says 3.0.7, the search snippet says 3.0.4. — [Spring blog: Spring HATEOAS 3.1 GA](https://spring.io/blog/2026/06/08/spring-hateoas-3-1-GA-3-0-7-and-2-5-3-released/)
- [Vendor blog/example] Spring's Jackson 3 post: Spring HATEOAS and Spring Data REST make heavy use of Jackson and need a full Jackson 3 migration. Neither supports a Jackson 2 operating mode. — [Spring blog: Introducing Jackson 3 support in Spring](https://spring.io/blog/2025/10/07/introducing-jackson-3-support-in-spring/)
- [Official docs] Spring Boot 4.1 has a Spring HATEOAS reference section and auto-configuration (`spring-boot-hateoas` module). — [Boot 4.1: Spring HATEOAS](https://docs.spring.io/spring-boot/4.1/reference/web/spring-hateoas.html); [Boot 4.1 auto-config classes: spring-boot-hateoas](https://docs.spring.io/spring-boot/4.1/appendix/auto-configuration-classes/spring-boot-hateoas.html)
- [Community/opinion] The Maven Central diff for Boot 4.0.0 shows HATEOAS going from 3.0.0-RC2 to 3.0.0 at Boot GA. — [mvnrepository spring-boot-hateoas 4.0.0 changes](https://badges.mvnrepository.com/artifact/org.springframework.boot/spring-boot-hateoas/4.0.0/changes)

### Inferences
- Assembler sketch (inference, built on the documented APIs):
  ```java
  EntityModel<ApplicationView> toModel(Application a) {
    var self = linkTo(methodOn(ApplicationController.class).get(a.id())).withSelfRel();
    var model = EntityModel.of(ApplicationView.from(a), self);
    for (Action act : a.allowedActions()) {
      switch (act) {
        case SUBMIT_STEP1 -> model.add(linkTo(methodOn(ApplicationController.class).submitStep1(a.id(), null, null)).withRel("submit-step1")
                                .andAffordance(afford(methodOn(ApplicationController.class).submitStep1(a.id(), null, null))));
        case CONFIRM      -> model.add(linkTo(methodOn(ApplicationController.class).confirm(a.id(), null)).withRel("confirm"));
        // ...
      }
    }
    return model;
  }
  ```
  With HAL-FORMS, each per-step request DTO's Bean Validation constraints become the form `properties`, so the client learns both which action is allowed and what payload it takes.
- With separate DTOs per step endpoint (section 4), affordances describe each step's payload precisely. With one polymorphic endpoint, HAL-FORMS cannot express a `oneOf`, which argues for per-step endpoints if HAL-FORMS is used.

### Gaps
- Whether `RepresentationModel.addIf(boolean, Supplier<Link>)` / `Links.andIf` exists in 3.x was not confirmed: the fetched portion of the reference did not show it. Check the Javadoc.
- The exact HATEOAS version managed by Boot 4.1.x was not confirmed from the Boot dependency-versions appendix (only from release highlights / search snippet).

---

## 4. Per-step payloads: separate DTO per endpoint vs one polymorphic endpoint; Jackson 3; validation groups; springdoc

### Takeaway
Boot 4 uses **Jackson 3 (`tools.jackson.*`)**, but **`jackson-annotations` keeps the `com.fasterxml.jackson.annotation` package**, so `@JsonTypeInfo`/`@JsonSubTypes` imports do not change. springdoc-openapi **v3.x is required for Boot 4** (springdoc.org documents 3.3.0). Its polymorphic converter is on by default and emits `oneOf`, though open issues exist around `oneOf` output. Separate DTOs per step endpoint are the lower-risk choice for OpenAPI and HAL-FORMS fidelity (inference).

### Cited Findings
- [Vendor blog/example] Jackson 3 moves the group/packages from `com.fasterxml.jackson` to `tools.jackson`, except "jackson-annotations which remains unchanged for backward-compatibility reasons". Jackson 3 uses an immutable `JsonMapper` instead of a mutable `ObjectMapper`, and Spring offers no `Jackson2ObjectMapperBuilder` equivalent. Boot 4 auto-configures Jackson 3 and deprecates Jackson 2 auto-configuration (`spring-boot-jackson2`, `spring.jackson2.*` prefix). `spring.jackson.use-jackson2-defaults` aligns the defaults with Boot 3 behaviour. — [Spring blog: Introducing Jackson 3 support in Spring](https://spring.io/blog/2025/10/07/introducing-jackson-3-support-in-spring/)
- [Official docs] In Boot 4, `jackson-bom.version` controls the Jackson 3 BOM and `jackson-2-bom.version` controls Jackson 2. — [OpenRewrite recipe: MigrateJacksonBomProperty](https://docs.openrewrite.org/recipes/java/spring/boot4/migratejacksonbomproperty) (OpenRewrite docs; secondary for Boot behaviour)
- [Community/opinion] Course port notes: Boot 4 brings Jackson 2→3, Hibernate 6→7 and Framework 6→7, and the package relocation is meant to let 2.x and 3.x share a classpath. — [JHU springboot4 port notes](https://jcs.ep.jhu.edu/content/html_single/springboot4-port-notes.html)
- [Official docs] springdoc.org documents springdoc-openapi **v3.3.0** (`springdoc-openapi-starter-webmvc-ui:3.3.0`) with "Spring-boot v4" support. v2.10.2 targets Boot 3.x and v1 targets Boot 2.x. — [springdoc.org](https://springdoc.org/)
- [Official docs] springdoc README: "For Spring-boot v4 support, make sure you use springdoc-openapi v3." — [springdoc-openapi GitHub](https://github.com/springdoc/springdoc-openapi)
- [Official docs] springdoc properties: `springdoc.model-converters.polymorphic-converter.enabled` (default `true`). `springdoc.one-of-as-ref` (default `false`, since 3.2.0) emits the `oneOf` unions found by the polymorphic converter as reusable component schemas. `one-of-ref-suffix` defaults to `Variant`. — [springdoc.org](https://springdoc.org/)
- [Community/opinion] Open springdoc issues on `oneOf` generation: #3103 proposes a toggle between polymorphic and composite output, and #2655 covers nested `oneOf`/`allOf` with `@JsonSubTypes`. Both were written against 2.x/Boot 3. — [springdoc #3103](https://github.com/springdoc/springdoc-openapi/issues/3103); [springdoc #2655](https://github.com/springdoc/springdoc-openapi/issues/2655)
- [Official docs] HAL-FORMS derives form properties from Bean Validation annotations on the affordance input type. — [Spring HATEOAS reference](https://docs.spring.io/spring-hateoas/docs/current/reference/html/)
- [Official docs] Spring MVC exposes per-error message codes for `MethodArgumentNotValidException` and `HandlerMethodValidationException` (validation failures render as ProblemDetail). — [Spring Framework 7.1: Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)

### Inferences
- Option A, a separate endpoint and DTO per step (recommended for this flow):
  ```java
  @PutMapping("/applications/{id}/steps/personal-info")
  ResponseEntity<EntityModel<ApplicationView>> submitPersonalInfo(@PathVariable UUID id,
        @RequestHeader("If-Match") String ifMatch, @Valid @RequestBody PersonalInfoRequest body) { ... }
  public record PersonalInfoRequest(@NotBlank String name, @Email String email) {}
  ```
  Each endpoint gets an exact OpenAPI schema and HAL-FORMS template, with no discriminator to handle. The step name in the URL maps 1:1 to `Action`.
- Option B, one endpoint with a polymorphic body, using a Java 21 sealed interface:
  ```java
  import com.fasterxml.jackson.annotation.JsonTypeInfo;   // unchanged package under Jackson 3
  import com.fasterxml.jackson.annotation.JsonSubTypes;
  @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "step")
  @JsonSubTypes({ @JsonSubTypes.Type(value = Step1.class, name = "STEP1"),
                  @JsonSubTypes.Type(value = Step2.class, name = "STEP2") })
  public sealed interface StepPayload permits Step1, Step2 {}
  public record Step1(@NotBlank String name) implements StepPayload {}
  ```
  Then use `switch (payload) { case Step1 s -> ...; case Step2 s -> ...; }`. Pattern matching makes the dispatch exhaustive. The costs: springdoc `oneOf`/discriminator output has had open issues, and HAL-FORMS cannot describe a union.
- Bean Validation groups (`@Validated(Step1.class)` on one shared DTO) are a third option. They make the contract implicit, because the schema shows all fields for every step, so they are not recommended for public APIs (inference).

### Gaps
- No source confirmed how springdoc 3.x handles Jackson 3 + `@JsonSubTypes` + `discriminator` mapping. Verify with a spike that generates `/v3/api-docs`.
- Whether Jackson 3 auto-detects permitted subtypes of sealed types without `@JsonSubTypes` was not checked in the Jackson 3 docs.
- The Spring Framework 7 reference on `@Validated` groups with `@RequestBody` was not fetched.

---

## 5. Persistence & concurrency: @Version, optimistic lock → 409/412 via ProblemDetail; ETag / If-Match

### Takeaway
Spring Framework 7.1 documents `ResponseEntity.eTag(...)` and `WebRequest.checkNotModified(...)` for GET 304 handling. For writes it only says you can answer **412 Precondition Failed** on conditional POST/PUT/DELETE to stop concurrent modification. **No built-in `If-Match` handling for writes is documented**, so the app compares `If-Match` with the aggregate's `@Version`. Errors render as RFC 9457 `ProblemDetail` from a `@RestControllerAdvice` (optionally extending `ResponseEntityExceptionHandler`).

### Cited Findings
- [Official docs] Spring Framework 7.1.0 MVC caching: `ResponseEntity.ok().cacheControl(...).eTag(version).body(book)` with the ETag taken from the entity version. A 304 with an empty body is sent when the request's conditional headers match. — [Spring Framework 7.1: HTTP Caching (MVC)](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-caching.html)
- [Official docs] `if (request.checkNotModified(eTag)) { return null; }`. There are three variants: eTag, lastModified, or both. — [same](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-caching.html)
- [Official docs] "For conditional `POST`, `PUT`, and `DELETE`, you can instead set the response to 412 (PRECONDITION_FAILED), to prevent concurrent modification." The page does not name `If-Match`. — [same](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-caching.html)
- [Official docs] `ShallowEtagHeaderFilter` computes ETags from the response body. It saves bandwidth but not CPU, and it does not help with write concurrency. — [same](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-caching.html)
- [Community/opinion] A Spring Framework issue reports that the lastModified overload of `checkNotModified` can return 304 when both `If-None-Match` and `If-Modified-Since` are present, even though the ETag changed. Not confirmed whether this is fixed in 7.x. — [spring-framework #29031](https://github.com/spring-projects/spring-framework/issues/29031)
- [Official docs] Error responses (Framework 7.1.0): `ProblemDetail` is RFC 9457. All Spring MVC exceptions implement `ErrorResponse`. `ResponseEntityExceptionHandler` is a base `@ControllerAdvice` class. Handlers may return `ProblemDetail` directly, and its `status` sets the HTTP status. Custom fields go in the `properties` map, which Jackson unwraps to top-level JSON. New in 7.1: "the ProblemDetail instance field is no longer set to the path." — [Spring Framework 7.1: Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)
- [Official docs] In Boot, `spring.mvc.problemdetails.enabled` auto-configures a `ResponseEntityExceptionHandler` with order 0. Custom advice must be ordered ahead of it. — [same](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)

### Inferences
- Pattern (inference):
  ```java
  // GET: return ETag = "\"" + aggregate.getVersion() + "\""
  // PUT/POST step: require If-Match; compare with loaded version before mutating
  @Transactional
  public Application submitStep(UUID id, long expectedVersion, StepCommand cmd) {
    var app = repo.findById(id).orElseThrow(NotFound::new);
    if (app.getVersion() != expectedVersion) throw new PreconditionFailed(app.getVersion()); // → 412
    app.apply(cmd);              // transition-table check → IllegalTransitionException → 409
    return app;                  // JPA @Version bump at flush; concurrent writer → OptimisticLockingFailureException → 409/412
  }

  @RestControllerAdvice @Order(Ordered.HIGHEST_PRECEDENCE)
  class ApiErrors {
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail conflict(OptimisticLockingFailureException e) {
      var pd = ProblemDetail.forStatusAndDetail(HttpStatus.PRECONDITION_FAILED /* or CONFLICT */, "Resource was modified");
      pd.setProperty("code", "VERSION_MISMATCH"); return pd;
    }
    @ExceptionHandler(IllegalTransitionException.class)
    ProblemDetail illegal(IllegalTransitionException e) {
      var pd = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
      pd.setProperty("allowedActions", e.allowed()); return pd;
    }
  }
  ```
  Status mapping: 412 when the client sent a stale `If-Match`. 428 Precondition Required when `If-Match` is missing on a write, if you make it mandatory. 409 for a disallowed transition, or for a lost race detected at flush without `If-Match`.
- The explicit version check before mutation gives a deterministic 412. `@Version` at flush catches races between the check and the commit.

### Gaps
- Not fetched in this pass: the Spring Data JPA reference section on `@Version`/optimistic locking and the `ObjectOptimisticLockingFailureException` Javadoc. The class hierarchy and translation behaviour above come from own knowledge and need verification.
- No Spring Framework 7.x feature for automatic `If-Match` evaluation on writes was found. The 7.1 caching page documents none.

---

## 6. Idempotency (Idempotency-Key) implementation options

### Takeaway
Spring has no built-in idempotency-key support. The header is standardised only as an **IETF Internet-Draft** (draft-ietf-httpapi-idempotency-key-header, latest revision -09 per datatracker, still a draft). Implementations are community starters or hand-rolled filter/interceptor + table with a **UNIQUE constraint** on (key, scope) and a request fingerprint.

### Cited Findings
- [Official docs] IETF httpapi WG draft "The Idempotency-Key HTTP Header Field": the client sends a key so the server can recognise retries of non-idempotent POST/PATCH. The value is a Structured Field string. The server may fingerprint the request, and a fingerprint mismatch fails the request instead of replaying the result. The latest revision found is -09, an active draft, not an RFC. — [datatracker: draft-ietf-httpapi-idempotency-key-header](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/); [draft -09](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header-09); [draft -06 text](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-06.txt)
- [Community/opinion] `idempotency-spring-boot-starter` (benhendayoussef, 1.1.0): `@Idempotent`, per-user/tenant `scope`, `require-key`. JDBC store is Postgres-only. — [Maven Central](https://central.sonatype.com/artifact/io.github.benhendayoussef/idempotency-spring-boot-starter)
- [Community/opinion] `idempotency-spring-boot-starter` (lu1tr0n, 0.0.6): JDBC/Redis backends, Stripe-style mismatch detection. — [Maven Central](https://central.sonatype.com/artifact/io.github.lu1tr0n/idempotency-spring-boot-starter)
- [Community/opinion] `spring-boot-starter-idempotency` (thgrcarvalho, 0.2.0): `@Idempotent`, in-memory or Redis. — [Maven Central](https://central.sonatype.com/artifact/io.github.thgrcarvalho/spring-boot-starter-idempotency)
- [Community/opinion] Idempotency4j: a core library plus a servlet-based Spring integration and starter. — [DEV: idempotency4j](https://dev.to/anaq_42/idempotency4j-javaspring-boot-idempotency-library-29f8)
- [Community/opinion] A DZone article argues that the database UNIQUE constraint is the real safeguard, because application-level duplicate checks race under concurrency. — [DZone: Idempotency under concurrency](https://dzone.com/articles/idempotency-under-concurrency)
- [Community/opinion] A tutorial lists "idempotency_key must be unique" as a core schema constraint. — [DEV: Idempotency keys in Spring Boot](https://dev.to/thellu/idempotency-keys-in-spring-boot-make-post-safe-against-retries-47f3)
- [Official docs] Camunda message publish supports a message ID used for deduplication. That is engine-side idempotency for the correlation step. — [Camunda: Connecting the workflow engine with your world](https://docs.camunda.io/docs/components/best-practices/development/connecting-the-workflow-engine-with-your-world/)

### Inferences
- Hand-rolled design (inference): a `HandlerInterceptor` or `OncePerRequestFilter` on POST `/applications` and POST `/applications/{id}/confirm` does an `INSERT INTO idempotency_record(key, scope, fingerprint, status, response_code, response_body, created_at)` with `UNIQUE(scope, key)`. On a duplicate:
  - same fingerprint and completed → replay the stored response
  - same fingerprint and in-flight → 409 (the draft suggests 409 for concurrent use)
  - different fingerprint → 422
  Do the insert in the same DB transaction as the aggregate change so the two commit atomically. Expire records with a TTL job.
- Layered idempotency: the HTTP key protects the API. The Camunda message ID / business-key correlation protects engine commands. The aggregate transition table makes repeating a step a no-op or a 409.
- PUT step endpoints with `If-Match` are already idempotent per version, so an Idempotency-Key matters mostly for the create (POST start) and confirm endpoints.

### Gaps
- None of the community libraries were checked for Spring Boot 4 / Jackson 3 compatibility. Treat them as unvetted.
- The exact status codes recommended in draft -09 (409/422/400) were not re-read from the -09 text itself.

---

## 7. Camunda 8 Spring integration (and Camunda 7 notes)

### Takeaway
Camunda 8.10 docs: `io.camunda:camunda-spring-boot-starter` (8.10.x) is **built on Spring Boot 4.1.x** (compatible with 4.2.x). `camunda-spring-boot-3-starter` exists for Boot 3.5, and `camunda-spring-boot-4-starter` is an explicit alias. The old Spring Zeebe SDK was **removed in 8.10**. Inject `CamundaClient`, use `@JobWorker` (autoComplete defaults to true) and `@Deployment`. Camunda 7 supports Boot 4.0/4.1 from 7.24.3 (with `-4` artifacts) and Boot 4 only from 7.24.17 (classic names). Camunda 7 is reaching end of life.

### Cited Findings
- [Official docs] Starter coordinates `io.camunda:camunda-spring-boot-starter:8.10.x`. The default artifact is bundled with Spring Boot 4.1.x and compatible with 4.2.x. `camunda-spring-boot-4-starter` is identical and targets Boot 4.1 explicitly. `camunda-spring-boot-3-starter` is bundled with Boot 3.5.x. Spring OSS support for 3.5 ended June 2026. The starter replaced the Spring Zeebe SDK in 8.8, and the SDK is removed in 8.10. — [Camunda 8 Spring Boot Starter: Getting started](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/)
- [Official docs] Code shapes shown: `@Autowired private CamundaClient client;`, `@JobWorker public void processOrder(@Variable String orderId, @Variable BigDecimal amount) {...}` (the job type defaults to the method name), and `@SpringBootApplication @Deployment(resources = "classpath:demoProcess.bpmn")`. — [same](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/)
- [Official docs] `@JobWorker` options:
  - `autoComplete` defaults to `true` and the method must be synchronous. Set `autoComplete = false` for manual completion; otherwise the two completions race.
  - Global and per-worker property overrides: `camunda.client.worker.defaults.auto-complete`, `camunda.client.worker.override.<name>.*`.
  - Errors: `CamundaError.bpmnError(code, msg)` for BPMN errors, `CamundaError.jobError(...)` with retries and backoff. Other exceptions decrement retries with a 0 backoff.
  - Variables: `@Variable` / `@VariablesAsType` fetch only the named variables.
  — [Camunda 8 Spring Boot Starter: Configuration](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/configuration/)
- [Official docs] Client properties: `camunda.client.mode` (`saas` or `self-managed`), plus `camunda.client.rest-address` and `camunda.client.grpc-address`, which must include the `http(s)://` scheme. — [same](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/configuration/)
- [Official docs] ZeebeClient → CamundaClient migration:
  - `CamundaClient.newClientBuilder()`, `zeebe.client.*` → `camunda.client.*`.
  - The default protocol changed from gRPC to REST.
  - User-task renames: `newUserTaskCompleteCommand()` → `newCompleteUserTaskCommand()`, `newUserTaskAssignCommand()` → `newAssignUserTaskCommand()`, `newUserTaskUpdateCommand()` → `newUpdateUserTaskCommand()`.
  — [Camunda: Migrate to the Camunda Java Client](https://docs.camunda.io/docs/apis-tools/migration-manuals/migrate-to-camunda-java-client/)
- [Official docs] The best-practice page shows create-instance (BPMN process ID, latest version, variables map) and publish-message (name, message ID for dedup, correlation key, variables) with the Java client. — [Camunda: Connecting the workflow engine with your world](https://docs.camunda.io/docs/components/best-practices/development/connecting-the-workflow-engine-with-your-world/)
- [Official docs] `newCorrelateMessageCommand()` correlates a message and waits until it is correlated to a process instance (synchronous result, unlike publish). This is documented in the ZeebeClient 8.6.2 Javadoc. — [ZeebeClient Javadoc 8.6.2](https://javadoc.io/static/io.camunda/zeebe-client-java/8.6.2/io/camunda/zeebe/client/ZeebeClient.html); CamundaClient Javadoc index: [javadoc.io camunda-client-java](https://javadoc.io/doc/io.camunda/camunda-client-java)
- [Community/opinion] A forum thread confirms `camundaClient.newCompleteUserTaskCommand` calls `/v2/user-tasks/{key}/completion` (REST v2) on 8.9. — [Camunda forum](https://forum.camunda.io/t/why-camundaclient-newcompleteusertaskcommand-is-requesting-v2-user-tasks-taskid-completion/64740)
- [Official docs] Camunda 7.24 Spring Boot compatibility:
  - Starter 7.24.0–7.24.2 supports Boot 3.5.x.
  - 7.24.3–7.24.16 supports Boot 3.5.x, 4.0.x, and 4.1.x (4.1 from 7.24.10). Use `-4` suffix artifacts such as `camunda-bpm-spring-boot-starter-4` for Boot 4.
  - "Starting with version 7.24.17, Spring Boot 3.5 is no longer supported… the artifacts with the `-4` suffix are replaced by the original artifact names."
  - The page banner says "Camunda 7 is reaching End of Life (EoL)".
  — [Camunda 7.24: Spring Boot Version Compatibility](https://docs.camunda.org/manual/7.24/user-guide/spring-boot-integration/version-compatibility/)
- [Official docs] C7 starters (group `org.camunda.bpm.springboot`): `camunda-bpm-spring-boot-starter`, `-rest`, `-webapp`, `-webapp-ee`, `-external-task-client`. They require Java 17. The only tested deployment is an executable JAR with embedded Tomcat and one embedded engine. — [Camunda 7.24: Spring Boot Integration](https://docs.camunda.org/manual/7.24/user-guide/spring-boot-integration/)
- [Community/opinion] Early Boot 4 + C7 7.24.2-ee report: startup error because `HibernateJpaAutoConfiguration` moved to `org.springframework.boot.hibernate.autoconfigure` in Boot 4. — [Camunda forum: Camunda 7 and Spring Boot 4](https://forum.camunda.io/t/camunda-7-and-spring-boot-4/67071)
- [Community/opinion] mvnrepository notes that 7.24.0 is the last Community Edition release on Maven Central. Later patches (7.24.3+, the Boot 4 line) are `-ee`. Unverified against an official statement. — [mvnrepository: Camunda BPM SpringBoot group](https://badges.mvnrepository.com/artifact/org.camunda.bpm.springboot)

### Inferences
- C8 adapter sketch (inference; method names from the docs above, builder chain shape from the Javadoc/best-practice page):
  ```java
  @Component
  class CamundaWorkflowAdapter implements WorkflowPort {
    private final CamundaClient client;
    public long start(UUID appId, Map<String,Object> vars) {
      return client.newCreateInstanceCommand().bpmnProcessId("application-flow").latestVersion()
          .variables(Map.of("applicationId", appId.toString())).send().join().getProcessInstanceKey();
    }
    public void stepSubmitted(UUID appId, String step, Map<String,Object> vars) {
      client.newCorrelateMessageCommand().messageName("step-submitted:" + step)
          .correlationKey(appId.toString()).variables(vars).send().join();      // sync: fails if no waiting subscription
      // alt: newPublishMessageCommand().messageName(..).correlationKey(..).messageId(idempotencyKey).timeToLive(..)
    }
    public void completeUserTask(long userTaskKey, Map<String,Object> vars) {
      client.newCompleteUserTaskCommand(userTaskKey).variables(vars).send().join();
    }
  }
  ```
  Use **correlate** (synchronous, errors if nothing is waiting) when the API must tell the client whether the engine accepted the step. Use **publish** with a `messageId` (buffered with a TTL, deduplicated) when fire-and-forget plus retry is acceptable.
- Modeling choice: steps as **message catch events** keyed by business key need no task-key lookup. Steps as **Camunda user tasks** need the API to find the active `userTaskKey` (stored on the aggregate by a job worker or found through a search query) before calling `newCompleteUserTaskCommand`.
- C7 equivalent: `RuntimeService.startProcessInstanceByKey(key, businessKey, vars)`, `RuntimeService.createMessageCorrelation(name).processInstanceBusinessKey(bk).setVariables(v).correlate()`, `TaskService.complete(taskId, vars)`. In C7 the engine is embedded and can share the app's Spring transaction manager and DB, which is the main architectural difference from C8. This comes from own knowledge: the fetched C7 page did not cover service beans or transactions.

### Gaps
- No fetched Camunda 8.10 page showed `newCreateInstanceCommand`/`newCorrelateMessageCommand`/`newPublishMessageCommand` in `CamundaClient` form. The builder method names above follow the Zeebe-era API, and only the user-task renames were confirmed. Check the 8.10 Java client docs/Javadoc.
- The C7 Spring Boot "Transactions" subpage and the `RuntimeService`/`TaskService` bean exposure were not fetched.
- The current exact 8.10.x patch version was not captured.

---

## 8. Transactions, outbox (Spring Modulith), ordering, testing (Camunda Process Test, Testcontainers)

### Takeaway
Camunda 8 is a remote system (official framing), so a local `@Transactional` covers only the app DB. A command sent to Camunda is not rolled back with it. The documented Spring tool for reliable "commit, then side-effect" is the **Spring Modulith Event Publication Registry (2.2.0)**: events are written to a publication log **in the business transaction**, listeners run after commit, and failed entries stay incomplete for retry or resubmission. That is effectively an outbox with at-least-once delivery, so engine calls must be idempotent. For tests, **Camunda Process Test** (`camunda-process-test-spring`, `@CamundaSpringProcessTest`) runs the engine in Testcontainers by default.

### Cited Findings
- [Official docs] Camunda: the engine is "a remote system for your applications, just like a database", reached over gRPC/REST. — [Camunda: Connecting the workflow engine with your world](https://docs.camunda.io/docs/components/best-practices/development/connecting-the-workflow-engine-with-your-world/)
- [Official docs] Spring Modulith 2.2.0:
  - The registry finds the transactional event listeners for an event and writes a log entry for each "as part of the original business transaction". By default it considers listeners meta-annotated `@TransactionalEventListener`.
  - An entry is marked completed only if its listener succeeds; otherwise "the log entry stays untouched so that retry mechanisms can be deployed".
  - Restart republishing is controlled by `spring.modulith.events.republish-outstanding-events-on-restart`.
  — [Spring Modulith: Working with Application Events](https://docs.spring.io/spring-modulith/reference/events.html)
- [Official docs] `@ApplicationModuleListener` = `@Async` + `@Transactional(propagation = REQUIRES_NEW)` + `@TransactionalEventListener`. Publication states are `PUBLISHED`, `PROCESSING`, `COMPLETED`, `FAILED`, `RESUBMITTED`, `ABANDONED` (2.2). Resubmission APIs are `FailedEventPublications.resubmit(...)` and `IncompleteEventPublications.resubmitIncompletePublications(...)`. Staleness and `resubmission.abandon-after-attempts` are configurable. — [same](https://docs.spring.io/spring-modulith/reference/events.html)
- [Official docs] Persistence starters: `spring-modulith-starter-jpa`, `-jdbc`, `-mongodb`, `-neo4j`. The JDBC starter also works in JPA apps but bypasses the JPA provider. Completion mode is `UPDATE` (default), `DELETE` or `ARCHIVE`. External outbox mode (`spring.modulith.events.externalization.mode=outbox`) uses `spring-modulith-starter-namastack` or `-jobrunr`. — [same](https://docs.spring.io/spring-modulith/reference/events.html)
- [Official docs] Camunda Process Test:
  - Spring artifact `camunda-process-test-spring` (test scope, `${camunda.version}`). With the Boot 3 starter, add `camunda-process-test-spring-boot-3`.
  - `@SpringBootTest` + `@CamundaSpringProcessTest` starts and stops the runtime.
  - The default runtime uses Testcontainers/Docker; a remote runtime (e.g. Camunda 8 Run) is the alternative.
  - Assertions look like `CamundaAssert.assertThat(processInstance).isActive()`.
  - CPT replaces Zeebe Process Test, removed in 8.10. `@PostConstruct`/`CommandLineRunner` setup isn't run per test.
  — [Camunda Process Test: Getting started](https://docs.camunda.io/docs/apis-tools/testing/getting-started/)

### Inferences
- Ordering (inference). Pick per command:
  1. **Save aggregate first, then call the engine through an outbox (Modulith listener).** The DB is the source of truth for API status and the engine catches up. Needs an intermediate status (e.g. `STEP1_SUBMITTED_PENDING_ENGINE`) or acceptance that the engine lags. The listener uses a Camunda message ID / business-key correlation so redelivery is harmless.
  2. **Call the engine first (synchronous correlate), then save the aggregate.** The API can return an engine error immediately. If the DB commit fails afterwards, the engine is ahead, so you need a compensating path or a reconciliation job worker that re-derives the aggregate status from the engine.
  3. **Start process:** save the aggregate (status `STARTED`, no instance key yet) and emit `ApplicationStarted`. The outbox listener calls `newCreateInstanceCommand` with `applicationId` as a variable/business correlation key, then stores the returned `processInstanceKey`. Reads never block on the engine.
  - Never call `CamundaClient` inside a `@Transactional` method and assume a DB rollback undoes it.
- Engine → app direction: `@JobWorker` handlers (inbound adapter) update the aggregate in their own `@Transactional` and should be idempotent, because job activation is at-least-once. With `autoComplete=true`, the job completes only after the method returns. If the DB commit succeeds but completion fails, the job is retried, so the handler must tolerate repeats (e.g. via the transition table: "already in target status → no-op").
- Testing pyramid (inference): plain unit tests for the transition table and aggregate; `@WebMvcTest` for controllers, ProblemDetail mapping and ETag; `@DataJpaTest` with Testcontainers Postgres for `@Version`; CPT `@CamundaSpringProcessTest` for BPMN + workers + adapter end-to-end; Modulith `Scenario`/publication tests for the outbox.

### Gaps
- No official Camunda statement explicitly recommending an outbox in front of C8 commands was found. The outbox recommendation is inference from the "remote system" framing plus Modulith docs.
- Whether a dedicated `camunda-process-test-spring-boot-4` artifact exists, or the default artifact covers Boot 4, was not confirmed. The CPT page links to a Boot 3/4 modules page that was not fetched.
- Spring Modulith's version in the Boot 4.1 BOM, and whether Boot manages it, was not checked (Modulith has its own BOM).
