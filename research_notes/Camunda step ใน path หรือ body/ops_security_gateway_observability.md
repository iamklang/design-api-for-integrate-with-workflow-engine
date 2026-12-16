# Cross-cutting operational consequences: step-in-path (A) vs action-in-body (B)

Scope: loan application wizard API (Spring Boot 4.1 / Spring Security 7.2 / Spring Framework 7.1, Java 21) in front of Camunda 8, exposed through Apigee X.
- **A**: `PUT /loan-applications/{id}/steps/{step}` (step is PERSONAL_INFO, INCOME, DOCUMENTS, CONFIRM, CANCEL)
- **B**: `POST /loan-applications/{id}/actions` with body `{ "action": "SUBMIT_INCOME", "data": {...} }`
- **Baseline**: one endpoint per step, for example `PUT /loan-applications/{id}/income`

Labels: [Official docs/spec], [Vendor/Tool docs], [Community/opinion]. All config and code under "Inferences" was written for this note (illustrative). It has not been compiled or deployed.

Versions seen on the pages fetched on 2026-12-15: Spring Security reference **7.2.0**, Spring Framework reference **7.1.0**, idempotency draft **-09** (21 Nov 2026).

---

## Q1. Per-step authorization in Spring Security 7 (servlet)

### Takeaway
A works with plain `authorizeHttpRequests`. Use one literal-step rule per step (`/loan-applications/*/steps/income`), or a single `{step}` rule whose `AuthorizationManager<RequestAuthorizationContext>` reads `context.getVariables().get("step")`. B cannot be authorized per action at the URL layer. Spring Security says it "only matches paths", so per-action checks move to method security (`@PreAuthorize` on the deserialized command) or to an explicit `AuthorizationManager` call in the use case. That puts the decision after body parsing, and it is easier to forget on a new action.

### Cited Findings
- [Official docs] Spring Security 7 drops `AntPathRequestMatcher` and `MvcRequestMatcher`: "In Spring Security 7, `AntPathRequestMatcher` and `MvcRequestMatcher` are no longer supported and the Java DSL requires that all URIs be absolute (less any context root)… Spring Security 7 will use `PathPatternRequestMatcher` by default." — [Spring Security migration-7 / web](https://docs.spring.io/spring-security/reference/6.5/migration-7/web.html)
- [Official docs] The servlet path is no longer inferred. To deploy under a non-default servlet path, use `PathPatternRequestMatcher.withDefaults().basePath("/mvc")`. — [Spring Security migration-7 / web](https://docs.spring.io/spring-security/reference/6.5/migration-7/web.html)
- [Official docs] The 7.2.0 authorize-http-requests page still says "Ant is the default language that Spring Security uses to match requests". It also says `requestMatchers` "will construct `RequestMatcher`s using a `PathPatternRequestMatcher.Builder` bean, if available". "Ant" appears to be loose wording for path-pattern syntax, which conflicts slightly with the migration guide. — [authorize-http-requests (7.2.0)](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)
- [Official docs] Patterns shown: `/endpoint`, `/resource/**`, and `/resource/{name}` (a path placeholder). — [authorize-http-requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)
- [Official docs] PathPattern syntax:
  - `?` matches one character.
  - `*` matches zero or more characters within one path segment.
  - `**` matches zero or more path segments, and only at the end of the pattern.
  - `{name}` captures one segment.
  - `{*name}` captures the rest of the path.
  — [Spring Framework PathPattern javadoc](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/web/util/pattern/PathPattern.html) (not re-fetched this session; standard javadoc)
- [Official docs] Method matching: `.requestMatchers(HttpMethod.GET).hasAuthority("read")`. The docs also recommend ending with `.anyRequest().denyAll()` so the rules form an allow list. — [authorize-http-requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)
- [Official docs] Rules are ordered and only the first match applies: "`AuthorizationFilter` processes these pairs in the order listed, applying only the first match to the request." — [authorize-http-requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)
- [Official docs] Path variables in SpEL: `.requestMatchers("/resource/{name}").access(new WebExpressionAuthorizationManager("#name == authentication.name"))`. The docs add: "Spring Security provides a mechanism for discovering path parameters so they can also be accessed in the SpEL expression." — [authorize-http-requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)
- [Official docs] `RequestAuthorizationContext` (since 5.5; 7.2.0 API) has `getRequest()` and `getVariables()`. `getVariables()` returns `Map<String,String>`: "a map containing key-value pairs representing extracted variable names and variable values". — [RequestAuthorizationContext javadoc 7.2.0](https://docs.spring.io/spring-security/reference/api/java/org/springframework/security/web/access/intercept/RequestAuthorizationContext.html)
- [Official docs] A custom `AuthorizationManager<RequestAuthorizationContext>` returns `AuthorizationResult authorize(Supplier<Authentication>, RequestAuthorizationContext)` and is wired with `.access(authz)`. — [authorize-http-requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)
- [Official docs] "**Spring Security only matches paths.** If you want to match query parameters, you will need a custom request matcher." The page gives a lambda `RequestMatcher` example on `request.getParameter(...)`. It says nothing about matching on the request body. — [authorize-http-requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)
- [Official docs] Method security:
  - `@EnableMethodSecurity` enables `@PreAuthorize`, `@PostAuthorize`, `@PreFilter` and `@PostFilter`. Spring Boot's security starter does not turn on method-level authorization by default.
  - Parameter names are resolved via `@P`, Spring Data `@Param`, the `-parameters` compiler flag, or debug symbols.
  - Custom beans can be called in SpEL (`@PreAuthorize("@authz.decide(#root)")`) and may return `Boolean`, `AuthorizationDecision` or `AuthorizationManager`.
  - A custom `AuthorizationManager<MethodInvocation>` can be registered through `AuthorizationManagerBeforeMethodInterceptor.preAuthorize(manager)`.
  — [Method Security](https://docs.spring.io/spring-security/reference/servlet/authorization/method-security.html)
- [Official docs] SpEL supports method invocation on objects (for example `#cmd.action()` on a record accessor). — [SpEL: Methods](https://docs.spring.io/spring-framework/reference/core/expressions/language-ref/methods.html) (not re-fetched this session)
- [Official docs] Security advisory CVE-2026-22753 concerns how the servlet path is handled when Spring Security 7's string-based matchers are combined with a published `PathPatternRequestMatcher.Builder` bean. 6.x is not affected. Keep Spring Security patched. — [CVE-2026-22753](https://spring.io/security/cve-2026-22753)

### Inferences
- **A, style 1: one literal rule per step (illustrative).** This is closest to the baseline and easy to read in a review. Put specific rules before any generic `{step}` rule, because the first match wins.
  ```java
  // ILLUSTRATIVE – Spring Security 7, servlet
  @Bean
  SecurityFilterChain api(HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(a -> a
        .requestMatchers(HttpMethod.PUT, "/loan-applications/*/steps/personal-info").hasAuthority("SCOPE_loan.apply")
        .requestMatchers(HttpMethod.PUT, "/loan-applications/*/steps/income").hasAuthority("SCOPE_loan.apply")
        .requestMatchers(HttpMethod.PUT, "/loan-applications/*/steps/documents").hasAuthority("SCOPE_loan.documents")
        .requestMatchers(HttpMethod.PUT, "/loan-applications/*/steps/confirm").hasAuthority("SCOPE_loan.submit")
        .requestMatchers(HttpMethod.PUT, "/loan-applications/*/steps/cancel").hasAnyAuthority("SCOPE_loan.apply", "ROLE_AGENT")
        .anyRequest().denyAll())            // allow-list: an unknown step is rejected at the filter
      .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()));
    return http.build();
  }
  ```
- **A, style 2: one templated rule plus a table-driven `AuthorizationManager` (illustrative).** It reads the `{step}` path variable before the controller runs or any body is parsed.
  ```java
  // ILLUSTRATIVE
  final class StepAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {
    private static final Map<String, Set<String>> REQUIRED = Map.of(
        "personal-info", Set.of("SCOPE_loan.apply"),
        "income",        Set.of("SCOPE_loan.apply"),
        "documents",     Set.of("SCOPE_loan.documents"),
        "confirm",       Set.of("SCOPE_loan.submit"),
        "cancel",        Set.of("SCOPE_loan.apply", "ROLE_AGENT"));
    @Override
    public AuthorizationResult authorize(Supplier<? extends Authentication> auth, RequestAuthorizationContext ctx) {
      Set<String> needed = REQUIRED.get(ctx.getVariables().get("step"));
      if (needed == null) return new AuthorizationDecision(false);          // unknown step -> deny
      boolean ok = auth.get().getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(needed::contains);
      return new AuthorizationDecision(ok);
    }
  }
  // .requestMatchers(HttpMethod.PUT, "/loan-applications/{id}/steps/{step}").access(new StepAuthorizationManager())
  // SpEL alternative:
  // .access(new WebExpressionAuthorizationManager("#step != 'documents' or hasAuthority('SCOPE_loan.documents')"))
  ```
  Check the exact generic signature of `authorize(...)` against the 7.2 `AuthorizationManager` javadoc. The docs example uses `Supplier<Authentication>`.
- **A: object-level (resource ownership) checks are the same as the baseline.** `ctx.getVariables().get("id")` can feed an ownership lookup. Ownership and "is this step allowed in the current Camunda state" are better done in the use case, because they need a database or Camunda lookup.
- **B: per-action authorization (illustrative).** URL rules can only express "may call `/actions` at all". The per-action decision moves into the application:
  ```java
  // ILLUSTRATIVE – @EnableMethodSecurity on a @Configuration class
  public record LoanActionCommand(LoanAction action, JsonNode data) {}
  @Service
  class LoanActionUseCase {
    @PreAuthorize("@actionAuthz.canPerform(authentication, #cmd.action(), #applicationId)")
    public ActionResult handle(UUID applicationId, LoanActionCommand cmd) { ... }
  }
  ```
  Or call it explicitly in the use case, which is easier to unit test and covers every action:
  ```java
  // ILLUSTRATIVE
  AuthorizationResult r = actionAuthorizationManager.authorize(SecurityContextHolder.getContext()::getAuthentication, cmd);
  if (!r.isGranted()) throw new AuthorizationDeniedException("action not permitted", r);
  ```
- **Pros and cons for B:**
  - (+) One `switch` over a sealed or enum action type can force a decision for every action at compile time.
  - (−) The decision runs after Jackson deserialization. An unauthorized caller can make the server parse arbitrary JSON bodies up to the size limit.
  - (−) The filter chain and access logs show only "POST /actions", so URL-rule security reviews no longer show the step-level policy.
  - (−) `@PreAuthorize` needs parameter names. The Boot starter parent compiles with `-parameters`, see [Spring Boot Maven plugin: using](https://docs.spring.io/spring-boot/maven-plugin/using.html) (not re-fetched). Without it, `#cmd` resolves to null and the expression fails or denies.
  - (−) Method security relies on proxies, so self-invocation bypasses it. This is standard Spring AOP behavior and was not re-verified this session.
- **B: a custom `RequestMatcher` that reads the body is a poor fit.** It would have to consume the servlet input stream before the controller and re-buffer it with a wrapper. The docs only show parameter-based matchers. This is an inference, not documented guidance.

### Gaps
- No Spring Security 7.2 page found that explicitly calls `PathPatternRequestMatcher` "the default" in present tense. The evidence is the migration guide's "Spring Security 7 will use…" plus the 7.2 page's "PathPatternRequestMatcher.Builder bean" wording.
- The exact `AuthorizationManager#authorize` generic signature in 7.2 (`Supplier<Authentication>` vs `Supplier<? extends Authentication>`) was not verified.

---

## Q2. Apigee X gateway policies (flows, scopes, quota or spike, threat protection, body extraction, analytics)

### Takeaway
A maps cleanly to Apigee conditional flows on `proxy.pathsuffix MatchesPath` and `request.verb`. Each step gets its own flow with its own `VerifyAccessToken <Scope>`, Quota and SpikeArrest. Order the specific flows before any `/steps/*` catch-all, because only the first matching flow runs. B needs `ExtractVariables` with `JSONPayload` in the PreFlow before the conditional flows can branch on `action`. That adds three costs:
- Payload parsing.
- A `Content-Type: application/json` dependency. If the action is not extracted, no action flow matches.
- A possible parser difference between Apigee's JSONPath and Jackson.

### Cited Findings
- [Vendor docs] "Only one conditional flow is executed per segment--the first flow whose condition evaluates to true." Conditional flows run after the PreFlow and before the PostFlow. A conditional flow's condition is evaluated on both the request and the response. — [Apigee: Controlling how a proxy executes with flows](https://docs.cloud.google.com/apigee/docs/api-platform/fundamentals/what-are-flows)
- [Vendor docs] `MatchesPath` (`~/`):
  - `*` matches one path element and `**` matches one or more path elements.
  - `"/animals/*"` matches `/animals/cats` but not `/animals/cats/wild`.
  - `Matches` (`~`) is literal with a `*` wildcard, and it is case sensitive.
  - `JavaRegex` (`~~`) must match the whole string and is case sensitive.
  - Example combined condition: `(proxy.pathsuffix MatchesPath "/reports") and (request.verb = "GET")`.
  — [Apigee: Flow variables and conditions](https://docs.cloud.google.com/apigee/docs/api-platform/fundamentals/flow-variables-and-conditions)
- [Vendor docs] OAuthV2 `VerifyAccessToken` with `<Scope>`:
  - The scope list is space-separated and must be static ("you can't use variables").
  - Verification succeeds "if at least one of the scopes listed is present in the access token".
  - Otherwise Apigee returns `steps.oauth.v2.InsufficientScope` with HTTP 403.
  - Example: `<OAuthV2 name="ValidateOauthScopePolicy"><Operation>VerifyAccessToken</Operation><Scope>READ WRITE</Scope></OAuthV2>`.
  — [Apigee OAuthV2 policy](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/oauthv2-policy)
- [Vendor docs] Quota:
  - `<Identifier ref="...">` creates separate counters per value. Without it, "the policy allots all call counts into a single counter".
  - Counters are scoped to the API proxy and keyed by the policy `name`. The same policy attached in several flows shares one counter. Different policy names have separate counters.
  - `<SharedName>` makes policies with the same value share a counter. `<CountOnly>` counts without enforcing, and `<EnforceOnly>` enforces without counting.
  - `<Class>` and `<Identifier>` cannot be used together.
  - Types are `calendar`, `rollingwindow` and `flexi`. `Distributed` and `Synchronous` trade accuracy against throughput.
  — [Apigee Quota policy](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/quota-policy)
- [Vendor docs] SpikeArrest:
  - `<Identifier ref>` groups requests, for example per client. If it is omitted, "one rate limit is enforced for all requests into that API proxy".
  - Rate syntax is `30ps` or `12pm`. `<MessageWeight ref>` sets per-request weight.
  - Apigee organizations should set `<UseEffectiveCount>true</UseEffectiveCount>` (sliding window synchronized across message processors).
  — [Apigee SpikeArrest policy](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/spike-arrest-policy)
- [Vendor docs] ExtractVariables `JSONPayload`:
  - Each `<Variable name=…>` has a `<JSONPath>`, for example `$.results[0].geometry.location.lat`.
  - "JSON extraction is performed only when message's `Content-Type` header is `application/json`."
  - If a path "does not evaluate to a valid field… the corresponding variable is not created."
  - Variable names are `<VariablePrefix>.name`.
  — [Apigee ExtractVariables policy](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/extract-variables-policy)
- [Vendor docs] DataCapture:
  - It captures "payload, HTTP headers, and path or query parameters… for use in Analytics" (custom reports and monitoring).
  - `<Collect ref="flow.var"/>` or an inline `<Collect><JSONPayload><JSONPath>$.x</JSONPath></JSONPayload></Collect>` writes to a pre-created data collector, for example `dc_data_collector`.
  - Limits: up to 100 variables per capture and 400 bytes per value (longer values are trimmed).
  - Each `<Capture>` needs a distinct collector. A collector used by several policies is overwritten by the last one to run.
  - Pay-as-you-go organizations need the API Analytics add-on.
  — [Apigee DataCapture policy](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/data-capture-policy)

### Inferences
- **A: proxy endpoint flows (illustrative).** Specific flows go first. A trailing generic or catch-all flow rejects unknown steps.
  ```xml
  <!-- ILLUSTRATIVE – ProxyEndpoint, basepath /v1 -->
  <PreFlow>
    <Request>
      <Step><Name>JTP-LoanBody</Name></Step>          <!-- JSONThreatProtection: depth, array, string length -->
      <Step><Name>SA-PerClient</Name></Step>          <!-- SpikeArrest Identifier=client_id, UseEffectiveCount=true -->
    </Request>
  </PreFlow>
  <Flows>
    <Flow name="step-documents">
      <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/steps/documents") and (request.verb = "PUT")</Condition>
      <Request>
        <Step><Name>OAuth-Verify-Scope-Documents</Name></Step>   <!-- <Scope>loan.documents</Scope> -->
        <Step><Name>Quota-Documents</Name></Step>                <!-- own counter, Identifier=client_id -->
      </Request>
    </Flow>
    <Flow name="step-confirm">
      <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/steps/confirm") and (request.verb = "PUT")</Condition>
      <Request>
        <Step><Name>OAuth-Verify-Scope-Submit</Name></Step>
        <Step><Name>Quota-Confirm</Name></Step>
      </Request>
    </Flow>
    <Flow name="step-other">        <!-- personal-info | income | cancel -->
      <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/steps/*") and (request.verb = "PUT")</Condition>
      <Request><Step><Name>OAuth-Verify-Scope-Apply</Name></Step></Request>
    </Flow>
    <Flow name="unknown">
      <Request><Step><Name>RF-404</Name></Step></Request>   <!-- no condition = catch-all, last -->
    </Flow>
  </Flows>
  ```
  If `step-other` were placed first, it would also match `/steps/documents` and `/steps/confirm`. The scope and quota policies for those two steps would then never run, because only the first match executes. This is the main operational risk of overlapping flows in A.
- **A: the step value for analytics** is a path segment. Use ExtractVariables `<URIPath><Pattern>/loan-applications/{id}/steps/{step}</Pattern></URIPath>` (URIPath is a standard ExtractVariables element, not re-fetched), then DataCapture `<Collect ref="loan.step"/>`. No body parsing is needed, so this works for any Content-Type and payload size.
- **B: PreFlow extraction plus action flows (illustrative).**
  ```xml
  <!-- ILLUSTRATIVE -->
  <ExtractVariables name="EV-Action">
    <Source>request</Source>
    <VariablePrefix>loan</VariablePrefix>
    <JSONPayload><Variable name="action"><JSONPath>$.action</JSONPath></Variable></JSONPayload>
    <IgnoreUnresolvedVariables>true</IgnoreUnresolvedVariables>
  </ExtractVariables>
  <PreFlow><Request>
    <Step><Name>JTP-LoanBody</Name></Step>
    <Step><Name>EV-Action</Name>
          <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/actions") and (request.verb = "POST")</Condition></Step>
  </Request></PreFlow>
  <Flows>
    <Flow name="action-upload-documents">
      <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/actions") and (request.verb = "POST") and (loan.action = "UPLOAD_DOCUMENTS")</Condition>
      <Request><Step><Name>OAuth-Verify-Scope-Documents</Name></Step><Step><Name>Quota-Documents</Name></Step></Request>
    </Flow>
    <Flow name="action-confirm">
      <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/actions") and (request.verb = "POST") and (loan.action = "CONFIRM")</Condition>
      <Request><Step><Name>OAuth-Verify-Scope-Submit</Name></Step></Request>
    </Flow>
    <!-- ... one flow per action ... -->
    <Flow name="action-missing-or-unknown">  <!-- loan.action null (wrong Content-Type / no field) or unknown value -->
      <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/actions")</Condition>
      <Request><Step><Name>RF-400-UnknownAction</Name></Step></Request>
    </Flow>
  </Flows>
  ```
- **Where B makes the gateway harder:**
  1. The body must be read and parsed at the gateway on every call, including document-sized payloads. Put JSONThreatProtection or size checks before ExtractVariables.
  2. Extraction happens "only when … `Content-Type` is `application/json`". Without a fail-closed catch-all flow, a client sending `text/plain` skips every action-specific scope and quota check while the backend may still parse it.
  3. Duplicate JSON keys (`{"action":"INCOME","action":"CONFIRM"}`) can create a parser difference between Apigee JSONPath and Jackson. The gateway authorizes one action and the backend executes another. Mitigate by rejecting duplicate keys in Jackson (strict duplicate detection) and by keeping the backend's own per-action authorization (Q1). This is an inference; neither Apigee nor Jackson behavior for duplicates was verified this session.
  4. `VerifyAccessToken <Scope>` cannot use variables, so B needs one OAuthV2 policy per action-scope group anyway. That is the same number of policies as A, plus the extraction step.
- **Per-step quotas** need separate Quota policy names (`Quota-Documents`, `Quota-Confirm`), because counters are per policy name. A single Quota keyed on `client_id + step/action` would need a composite identifier variable, for example built with AssignMessage `AssignVariable`/`Template` as `{client_id}:{loan.action}`. That is an inference; composite identifiers are not shown in the Quota docs.
- **Analytics for B:** DataCapture can collect `$.action` inline via `JSONPayload` without a separate ExtractVariables step. It is still a body read, and the 400-byte and 100-variable limits apply.

### Gaps
- No Apigee documentation found that quantifies the latency or CPU cost of JSONPayload extraction or DataCapture on large bodies.
- Not confirmed whether `MatchesPath` is case sensitive. The page states case sensitivity only for `Matches` and `JavaRegex`.
- Not confirmed whether `Content-Type: application/json; charset=utf-8` satisfies the ExtractVariables "application/json" requirement.
- The StatisticsCollector policy is not mentioned on the Apigee X DataCapture page. Its status in Apigee X was not verified (DataCapture is the documented Apigee X mechanism).
- The JSONThreatProtection policy page was not fetched. Its element names in the XML above are not quoted from the docs.

---

## Q3. Metrics and tracing: `http.server.requests`, `uri`, `http.route`, custom step key

### Takeaway
In Spring Framework 7.1 the `uri` low-cardinality tag is the handler's URI pattern. For A, every step therefore records under one series, `uri=/loan-applications/{id}/steps/{step}`. For B, every action records under `uri=/loan-applications/{id}/actions`. Neither style gives per-step metrics out of the box. Only the baseline does, through a distinct `uri` per step. Both A and B need a custom bounded `step` or `action` low-cardinality key added through an extended `DefaultServerRequestObservationConvention`.
- For A the value is available from path variables before the handler runs.
- For B the value is known only after the body is deserialized, so the controller must pass it on, for example as a request attribute.

OpenTelemetry's stable `http.route` is a template. Span names are `{method} {http.route}`, so traces likewise do not separate steps in A or B without a custom attribute.

### Cited Findings
- [Official docs] Observation name `http.server.requests` (or `http.server.request.duration` with the OpenTelemetry convention).
  - Low-cardinality keys: `error`, `exception` (deprecated), `method`, `outcome`, `status`, `uri`.
  - High-cardinality key: `http.url`.
  - `uri` is the "URI pattern for the matching handler if available, falling back to `REDIRECTION` for 3xx responses, `NOT_FOUND` for 404 responses, `root` for requests with no path info, and `UNKNOWN` for all other requests."
  — [Spring Framework 7.1 Observability](https://docs.spring.io/spring-framework/reference/integration/observability.html)
- [Official docs] Customize by extending `DefaultServerRequestObservationConvention` and overriding `getLowCardinalityKeyValues(ServerRequestObservationContext)`, for example `super.getLowCardinalityKeyValues(context).and(custom(context))`. `context.getCarrier()` is the request. A custom `ObservationFilter` is an alternative for post-processing. — [Spring Framework 7.1 Observability](https://docs.spring.io/spring-framework/reference/integration/observability.html)
- [Official docs] "Applications need to configure the `org.springframework.web.filter.ServerHttpObservationFilter` Servlet filter". The observation scope covers filters ordered after it and request handling. `ServerHttpObservationFilter.recordHandledException(request, ex)` records handled exceptions. — [Spring Framework 7.1 Observability](https://docs.spring.io/spring-framework/reference/integration/observability.html)
- [Official docs] Cardinality rule, quoted from Spring: "Low cardinality values are contributed to metrics only. Conversely, 'high cardinality' values are unbounded (for example, HTTP request URIs) and are only contributed to traces." — [Spring Framework 7.1 Observability](https://docs.spring.io/spring-framework/reference/integration/observability.html). Micrometer defines low cardinality as "a bounded number of possible values" (example: `/example/{userId}`) and high cardinality as "an unbounded number" (example: `/example/user1234`). — [Micrometer Observation introduction](https://docs.micrometer.io/micrometer/reference/observation/introduction.html)
- [Official spec] OTel `http.route` (Stable): "The matched route template for the request. This MUST be low-cardinality and include all static path segments". It "MUST NOT be populated when this is not supported by the HTTP server framework". Server span names "SHOULD be `{method} {target}`" with target = `http.route`, and "Instrumentation MUST NOT default to using URI path as a `{target}`." — [OTel semconv HTTP spans](https://opentelemetry.io/docs/specs/semconv/http/http-spans/)

### Inferences
- **A: convention reading the path variable (illustrative).** Bound the value to the enum, because the path variable is attacker-controlled and an unbounded value would explode metric series.
  ```java
  // ILLUSTRATIVE – register as a @Bean; Boot's MVC observation auto-config picks up a ServerRequestObservationConvention bean
  @Component
  class LoanStepObservationConvention extends DefaultServerRequestObservationConvention {
    private static final Set<String> STEPS = Set.of("personal-info","income","documents","confirm","cancel");
    @Override
    public KeyValues getLowCardinalityKeyValues(ServerRequestObservationContext ctx) {
      return super.getLowCardinalityKeyValues(ctx).and(KeyValue.of("loan.step", step(ctx)));
    }
    private String step(ServerRequestObservationContext ctx) {
      @SuppressWarnings("unchecked")
      Map<String,String> vars = (Map<String,String>) ctx.getCarrier()
          .getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
      String s = vars == null ? null : vars.get("step");
      return s != null && STEPS.contains(s) ? s : "none";   // bounded
    }
  }
  ```
  Low-cardinality keys are computed when the observation stops, after handler mapping, so the template variables are available. This is inferred from the convention's role and was not verified in the docs.
- **B: same convention, value supplied by the controller (illustrative).**
  ```java
  // controller, after Jackson has produced a LoanActionCommand with enum action
  request.setAttribute("loan.action", cmd.action().name());     // enum -> bounded
  // convention: KeyValue.of("loan.action", Optional.ofNullable(ctx.getCarrier().getAttribute("loan.action")).map(Object::toString).orElse("none"))
  ```
  Requests rejected before deserialization record `loan.action=none`, for example 400 malformed JSON, 415 wrong Content-Type, or 413 too large. Error-rate dashboards per action therefore under-count failures. A does not have this blind spot, because the step is in the URL.
- **Tracing.** Spring's text says low-cardinality keys go to "metrics only". In common Micrometer Tracing setups, low-cardinality keys also become span tags, but this was not verified this session (see Gaps). To be safe, also add a high-cardinality or span attribute such as `loan.step` / `loan.action` and `loan.application.id` (the application ID stays high-cardinality, so it belongs in traces only).
- **Do not rewrite `http.route` or `uri`** to include the concrete step, for example by rendering `/loan-applications/{id}/steps/income`. In A, that departs from the OTel definition ("matched route template"). Use a separate application-namespaced attribute instead. The baseline gets distinct `http.route` values per step without any customization. That is a real observability advantage of the baseline over both A and B.
- **Span names:** A produces `PUT /loan-applications/{id}/steps/{step}` and B produces `POST /loan-applications/{id}/actions`. Neither shows the step in trace lists. Optionally set the contextual name, for example `getContextualName` → `"PUT loan step income"`. That is a deviation from the OTel span-naming guidance and should be a conscious choice.

### Gaps
- No primary source fetched confirms whether Micrometer Tracing adds low-cardinality `KeyValues` as span tags. Spring's page says "metrics only", which conflicts with commonly observed behavior.
- `ServerHttpObservationFilter.findObservationContext(HttpServletRequest)` (to enrich the context from the controller) is not documented on the Spring Framework 7.1 page. Its presence in the 7.1 API was not verified.
- Not verified on a Spring Boot 4.1 page: whether Boot auto-registers `ServerHttpObservationFilter` and auto-applies a `ServerRequestObservationContext` convention bean.

---

## Q4. Logging, audit and MDC

### Takeaway
A gives step-level access logs for free: the step is in the request line that Apigee, the load balancer and the servlet container log. B shows only `POST /actions`, so step context exists only where the application adds it (MDC, audit rows). In both styles the audit table should store the business step or action, the Camunda correlation (process instance key, job or user-task key), and the idempotency key.

### Cited Findings
- [Official docs] Spring's `uri` tag and OTel `http.route` are templates, not concrete paths (see Q3), so metric and trace backends do not show the step for A or B without customization. — [Spring Framework Observability](https://docs.spring.io/spring-framework/reference/integration/observability.html); [OTel HTTP spans](https://opentelemetry.io/docs/specs/semconv/http/http-spans/)
- [Vendor docs] Apigee DataCapture can record path parameters, headers or payload fields for analytics, within a 400-byte per-value limit. — [Apigee DataCapture](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/data-capture-policy)

### Inferences
- **MDC (illustrative).**
  - A: a `OncePerRequestFilter` placed after handler mapping cannot see the template variables yet. Instead, use a `HandlerInterceptor.preHandle` (variables are available) or set MDC in the controller.
  - B: MDC can be set only after deserialization, so 400, 413 and 415 log lines carry no action.
  ```java
  // ILLUSTRATIVE – HandlerInterceptor (A) / controller (B)
  MDC.put("loan.applicationId", id.toString());
  MDC.put("loan.step", step);                    // A: from path var; B: cmd.action().name()
  MDC.put("idempotencyKey", request.getHeader("Idempotency-Key"));
  try { ... } finally { MDC.remove("loan.step"); MDC.remove("loan.applicationId"); MDC.remove("idempotencyKey"); }
  ```
- **Audit table (illustrative columns):**
  - `id`, `occurred_at`, `application_id`
  - `step_or_action` (enum), `http_method`, `route_template`
  - `actor_sub`, `actor_client_id`, `granted_scopes`
  - `idempotency_key`, `request_fingerprint` (SHA-256 of the canonical body plus the step/action)
  - `outcome` (ACCEPTED, REJECTED_AUTHZ, REJECTED_STATE, DUPLICATE_REPLAY)
  - `camunda_process_instance_key`, `camunda_job_or_task_key`
  - `trace_id`
  - For B, store `action` explicitly. It cannot be reconstructed from the access log. For A it can, but it should still be stored explicitly.
- Recording authorization denials: in A, URL-level denials happen in the security filter and never reach the controller. Audit them through an `AuthorizationDeniedEvent` listener or the access log. In B, denials happen in the use case and are naturally auditable alongside the action.

### Gaps
- SLF4J MDC, Spring Boot log-correlation and `AuthorizationEventPublisher` pages were not fetched this session. The patterns above are standard but not re-cited.

---

## Q5. Idempotency-Key scoping (draft-ietf-httpapi-idempotency-key-header-09)

### Takeaway
The draft does not bind a key to a target URI, method or client. It says keys "MUST NOT be reused with another request with a different request payload", lets the resource "define what makes a key unique", and suggests combining the key with "client specific attributes". In A, each step is a distinct target and PUT is already idempotent by HTTP semantics. In B, all actions share one target, so the server must scope keys at least by (client, application id) and include `action` in the fingerprint. Otherwise a reused key could replay the stored INCOME response for a CONFIRM request.

### Cited Findings
- [Official spec – Internet-Draft] Latest version is -09, dated 21 Nov 2026 and expiring 25 May 2027. It is still an Internet-Draft, not an RFC. — [draft-ietf-httpapi-idempotency-key-header](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/)
- [Official spec – I-D] "The idempotency key MUST be unique and MUST NOT be reused with another request with a different request payload." "A resource MAY define what makes a key unique". Otherwise keys are the same only if the values match exactly. Section 5 suggests "combining the idempotency key sent by the client with other client specific attributes". The draft does not explicitly scope keys per URI or method. — [draft -09](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/)
- [Official spec – I-D] Error and lifecycle rules:
  - A fingerprint is optional ("A resource MAY compute a fingerprint of the request payload"). Without one, the server "cannot detect a key reused with a different payload".
  - Key reuse with a different payload → SHOULD return 422.
  - A concurrent retry while the original is still processing → SHOULD return 409.
  - A missing key on a documented idempotent operation → 400.
  - Expiry is resource-defined and SHOULD be documented.
  — [draft -09](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/)
- [Official spec] PUT is idempotent by definition and POST is not. — [RFC 9110 §9.2.2](https://www.rfc-editor.org/rfc/rfc9110#section-9.2.2) (not re-fetched)

### Inferences
- **A:** a natural store key is `(client_id, PUT, /loan-applications/{id}/steps/{step}, Idempotency-Key)`. The fingerprint is a hash of the body. Because PUT is idempotent, the header is optional in A. A full-replacement PUT of a step's data can be retried safely. It still helps with side effects such as Camunda job completion or message correlation, where the first completion succeeds and a retry fails because the job is already completed.
- **B:** every action is a POST to the same URI. Store key `(client_id, application_id, Idempotency-Key)` with fingerprint = hash(`action` + canonical `data`). Results:
  - Same key + same action + same data → replay the stored response.
  - Same key + different action → 422 (key misuse).
  - In-flight duplicate → 409.
  If the fingerprint covers only `data`, or no fingerprint is computed, a client bug that reuses a key across `SUBMIT_INCOME` and `CONFIRM` silently returns the INCOME response and never confirms. The draft explicitly allows that outcome when no fingerprint is used.
- **Do not scope B keys by path alone.** `/loan-applications/{id}/actions` is shared by all actions, so path-scoped uniqueness gives no separation between actions.
- **The gateway does not help with idempotency in either style.** Apigee has no documented built-in idempotency-key store in the pages fetched, so this is backend work. If Apigee caching (ResponseCache) were used for replay, B would need the action in the cache key, which means body extraction again. Not verified; treat as a design caution.

### Gaps
- The draft does not discuss whether keys should be scoped across different endpoints. Any per-URI scoping is an implementation choice, not draft text.

---

## Q6. Caching and CDN (brief)

### Takeaway
Neither style is cacheable in practice. PUT responses are not cacheable, and POST is cacheable only with explicit freshness information and Content-Location, which this API would not use. This is the same as the baseline and is not a differentiator.

### Cited Findings
- [Official spec] "Responses to the PUT method are not cacheable." POST responses are cacheable only with explicit freshness information and a matching Content-Location. — [RFC 9110 §9.3.4](https://www.rfc-editor.org/rfc/rfc9110#section-9.3.4), [RFC 9110 §9.3.3](https://www.rfc-editor.org/rfc/rfc9110#section-9.3.3) (not re-fetched)

### Inferences
- A side benefit of either option: a `GET /loan-applications/{id}` (or `/steps/{step}` in A) read model stays cacheable with ETags, independent of the write style.

### Gaps
- None material.

---

### Summary matrix (inference from the findings above)

| Concern | Baseline (`PUT …/income`) | A (`PUT …/steps/{step}`) | B (`POST …/actions` + body) |
|---|---|---|---|
| Spring Security URL rules | one rule per endpoint | literal-step rules, or `{step}` + `getVariables()` | URL only says "may call /actions"; per-action check moves to `@PreAuthorize`/use case, after parsing |
| Apigee flow routing | path + verb | path + verb; order specific before `/steps/*` (first match wins) | ExtractVariables JSONPayload in PreFlow; needs `application/json`; fail-closed catch-all; duplicate-key parser difference |
| Per-step scope/quota at gateway | trivial | trivial (one flow per step) | possible, but depends on body extraction |
| Metrics `uri` / OTel `http.route` | distinct per step | single template, so a custom `loan.step` tag is needed (available pre-handler) | single template, so a custom `loan.action` tag is needed (only after deserialization; early 4xx untagged) |
| Access logs | step visible | step visible | step invisible |
| Idempotency scope | (client, path) natural; PUT idempotent | (client, path) natural; PUT idempotent | must include action in fingerprint; same URI for all actions; POST not idempotent |
| Caching | n/a | n/a | n/a |
