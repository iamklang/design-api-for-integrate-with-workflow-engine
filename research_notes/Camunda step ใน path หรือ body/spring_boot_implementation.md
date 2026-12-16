# Generic "workflow step" endpoints in Spring Boot 4.1 in front of Camunda 8.10: Option A (step in path) vs Option B (action in body), implementation notes

Scope: a loan application wizard (PERSONAL_INFO, INCOME, DOCUMENTS, CONFIRM, CANCEL) on Spring Boot 4.1.x, Spring Framework 7.x, Jackson 3, Java 21 and Camunda 8.10. Both options share one pipeline: idempotency, then If-Match/@Version, then the transition table, then audit, then the outbox (Spring Modulith), then Camunda message correlation. Errors are returned as RFC 9457 `ProblemDetail`.

**Evidence labels**
- [Official docs]: Spring, Camunda and RFC pages.
- [Vendor/Tool docs]: Jackson GitHub and Javadoc.
- [Community/opinion]: other sources.
- [Local experiment]: behaviour I measured on 2026-12-15 against the real jars.
  - **Setup.** A throwaway Spring Boot 4.1.3 project, run offline from the user's `~/.m2`. Its BOM resolved to **spring-webmvc 7.0.11, jackson-databind 3.1.8 and hibernate-validator 9.1.6.Final**. Each test was `@WebMvcTest` with MockMvc.
  - **Location.** The sources sit in the ephemeral scratchpad `/private/tmp/claude-501/s/779808789750/scratchpad/exp`. The results are copied verbatim into the tables below.
  - **Bytecode checks.** I read API signatures with `javap` from `camunda-client-java 8.8.3`, `camunda-process-test-java 8.8.3`, `spring-boot-webmvc 4.1.3`, `spring-webmvc 7.0.11` and `jackson-databind`/`jackson-core 3.1.8`.

**All application code in this file is ILLUSTRATIVE.** I wrote it for this note. The snippets that mirror the experiments compiled and ran, but the full pipeline was not compiled as one unit. Where I could not verify an API name, it is marked **[unverified]**.

---

## Q1. Option A: `PUT /loan-applications/{id}/steps/{step}`. Path-variable-to-enum binding, a body whose type depends on the path, programmatic validation, concrete vs pattern paths

### Takeaway
Spring's default String-to-enum conversion is case-sensitive and exact. `income` and `personal-info` both fail with `MethodArgumentTypeMismatchException`, which becomes a **400**. That holds even with Boot's `spring.mvc.problemdetails.enabled=true`.

- **Kebab-case slugs.** Register a `Converter<String, Step>` through `WebMvcConfigurer.addFormatters`.
- **404 instead of 400.** Override `ResponseEntityExceptionHandler.handleTypeMismatch`, or restrict the path variable with a regex so unknown steps never match a handler.
- **Per-step body type.** The least-magic way is `@RequestBody JsonNode`, then `JsonMapper.treeToValue(node, handler.payloadType())`, then a programmatic `jakarta.validation.Validator`.
- **Concrete paths.** A literal `.../steps/INCOME` mapping beats `.../steps/{step}` in Spring MVC, so you can mix one typed per-step method with a generic fallback.

### Cited Findings

**Path variable conversion and failure status**
- `@PathVariable` (and `@RequestParam`, `@RequestHeader` and others) is "automatically converted to the appropriate type, or `TypeMismatchException` is raised." Custom types can be registered. — [Official docs: Spring MVC Request Mapping](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-requestmapping.html)
- You customise conversion "through a `WebDataBinder` … or by registering `Formatters` with the `FormattingConversionService`." An empty value that converts to `null` is treated as missing (`Missing…Exception`). — [Official docs: Spring MVC Type Conversion](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-methods/typeconversion.html)
- **Measured default behaviour (Boot 4.1.3, no custom converter), `enum Step {PERSONAL_INFO, INCOME, DOCUMENTS}`, `@PathVariable Step step`.** — [Local experiment E1]

  | Request path segment | Status | Resolved exception |
  |---|---|---|
  | `DOCUMENTS` | 200 | none |
  | `documents` | **400** | `MethodArgumentTypeMismatchException: Method parameter 'step': Failed to convert value of type 'java.lang.String' to required type 'exp.Step' … for value [documents]` |
  | `personal-info` | **400** | same exception |
  | `foo` | **400** | same exception |

  So in a Boot 4.1.3 MVC app the default String-to-enum conversion is **case-sensitive**. Lowercase did not bind.
- With `spring.mvc.problemdetails.enabled=true`, the same failure renders as `application/problem+json`: `{"detail":"Failed to convert 'step' with value: 'foo'","instance":"/apps/1/steps/foo","status":400,"title":"Bad Request"}`. — [Local experiment E2]
- A `Converter<String, Step2>` registered in `WebMvcConfigurer.addFormatters`, doing `Step2.valueOf(s.trim().replace('-', '_').toUpperCase(Locale.ROOT))`, made `/v2/1/steps/personal-info` bind to `PERSONAL_INFO` (200). An unknown slug still produced `MethodArgumentTypeMismatchException`, giving 400 problem+json. — [Local experiment E2]
- `ResponseEntityExceptionHandler` in spring-webmvc 7.0.11 exposes these protected hooks, among others:
  - `handleTypeMismatch(TypeMismatchException, HttpHeaders, HttpStatusCode, WebRequest)`
  - `handleHttpMessageNotReadable(...)`
  - `handleMethodArgumentNotValid(...)`
  - `handleHandlerMethodValidationException(...)`
  - `handleNoResourceFoundException(...)`
  - `createProblemDetail(Exception, HttpStatusCode, String, String, Object[], WebRequest)`

  — [Local experiment: javap of spring-webmvc 7.0.11]; class purpose: "convenient base class for an @ControllerAdvice that handles all Spring MVC exceptions, and any `ErrorResponseException`" — [Official docs: Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)

**Pattern precedence (concrete vs `{step}`)**
- "A pattern is more specific if it has a lower count of URI variables (counted as 1), single wildcards (counted as 1), and double wildcards (counted as 2). Given an equal score, the longer pattern is chosen…" Matching is done by `PathPattern.SPECIFICITY_COMPARATOR`. — [Official docs: Spring MVC Request Mapping](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-requestmapping.html)
- PathPattern supports a regex on a variable, `{name:[a-z]+}`. A non-matching value means the pattern does not match at all. — [Official docs: Spring MVC Request Mapping](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-requestmapping.html)
- Measured: with both `@PutMapping("/apps/{id}/steps/{step}")` and `@PutMapping("/apps/{id}/steps/INCOME")` present, `PUT /apps/1/steps/INCOME` was routed to the **concrete** method. `PUT /apps/1/steps/DOCUMENTS` went to the generic one. — [Local experiment E1]

**Reading a body whose type depends on the path (Jackson 3)**
- `@RequestBody JsonNode` bound to `tools.jackson.databind.node.ObjectNode` in Boot 4.1.3 (Jackson 3). — [Local experiment E1]
- In jackson-databind 3.1.8, `ObjectMapper` (and so `JsonMapper`) has `treeToValue(JsonNode, Class<T>)`, `treeToValue(TreeNode, JavaType)` and `treeToValue(JsonNode, TypeReference<T>)`. All declare `throws tools.jackson.core.JacksonException`. — [Local experiment: javap jackson-databind 3.1.8]
- Jackson 3 renames `JsonProcessingException` to `JacksonException`, which "now extends `RuntimeException` and NOT `IOException`". `JsonMappingException` becomes `DatabindException`. Imports move from `com.fasterxml.jackson.` to `tools.jackson.`, "EXCEPT NOT for `com.fasterxml.jackson.annotation`". `ObjectMapper` is immutable and configured through `JsonMapper.builder()`/`rebuild()`. — [Vendor/Tool docs: Migrating to Jackson 3](https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md)
- `JacksonException` in jackson-core 3.1.8 exposes `getPath()` (a `List<Reference>` with `getPropertyName()`/`getIndex()`), `getPathReference()` and `getOriginalMessage()`. That is enough to build a JSON-pointer-like `errors[].pointer`. — [Local experiment: javap jackson-core 3.1.8]
- Unknown JSON properties were **silently ignored** under Boot 4.1.3 defaults: `{"action":"CONFIRM","data":{"accepted":true,"bogus":1},"x":2}` returned 200. — [Local experiment E3]. The Jackson 3 migration guide lists default changes for `FAIL_ON_UNKNOWN_PROPERTIES`, `FAIL_ON_NULL_FOR_PRIMITIVES`, `FAIL_ON_TRAILING_TOKENS` and `READ_ENUMS_USING_TO_STRING`. — [Vendor/Tool docs: Migrating to Jackson 3](https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md)
- `WebMvcConfigurer.addArgumentResolvers` is the hook for a custom `HandlerMethodArgumentResolver`. Custom resolvers are consulted after the built-in ones, so a custom parameter must not also carry `@RequestBody`. — [Official docs: WebMvcConfigurer Javadoc](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/web/servlet/config/annotation/WebMvcConfigurer.html) (ordering statement from Javadoc knowledge, page not re-fetched this session)

**PUT semantics**
- PUT is defined as idempotent, along with GET, HEAD, OPTIONS and DELETE. — [Official docs: RFC 9110 §9.2.2](https://www.rfc-editor.org/rfc/rfc9110#name-idempotent-methods)

### Inferences

#### A.1 Step enum with slug and message name (illustrative)

```java
package com.example.loan.workflow;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/** ILLUSTRATIVE. One enum is the single source of truth for path slug, action name and Camunda message name. */
public enum Step {
    PERSONAL_INFO("personal-info", "SUBMIT_PERSONAL_INFO", "loan.personal-info.submitted"),
    INCOME       ("income",        "SUBMIT_INCOME",        "loan.income.submitted"),
    DOCUMENTS    ("documents",     "SUBMIT_DOCUMENTS",     "loan.documents.submitted"),
    CONFIRM      ("confirm",       "CONFIRM",              "loan.application.confirmed"),
    CANCEL       ("cancel",        "CANCEL",               "loan.application.cancelled");

    private final String slug;
    private final String action;
    private final String messageName;

    Step(String slug, String action, String messageName) {
        this.slug = slug; this.action = action; this.messageName = messageName;
    }

    private static final Map<String, Step> BY_SLUG =
            Arrays.stream(values()).collect(Collectors.toUnmodifiableMap(s -> s.slug, Function.identity()));

    public static Optional<Step> fromSlug(String raw) {
        return raw == null ? Optional.empty() : Optional.ofNullable(BY_SLUG.get(raw.trim()));
    }

    public String slug() { return slug; }
    public String action() { return action; }
    public String messageName() { return messageName; }
}
```

#### A.2 Path converter, and a choice between 400 and 404 (illustrative)

```java
package com.example.loan.web;

import com.example.loan.workflow.Step;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** ILLUSTRATIVE. Accept only canonical kebab-case slugs ("income", "personal-info"). */
final class StepSlugConverter implements Converter<String, Step> {
    @Override
    public Step convert(String source) {
        // Throwing here is wrapped by Spring into ConversionFailedException -> MethodArgumentTypeMismatchException
        return Step.fromSlug(source)
                .orElseThrow(() -> new IllegalArgumentException("Unknown step '" + source + "'"));
    }
}

@Configuration
class WebConfig implements WebMvcConfigurer {
    @Override
    public void addFormatters(FormatterRegistry registry) {
        registry.addConverter(new StepSlugConverter());
    }
}
```

**Getting 404 for an unknown step.** There are two ways.

1. **Regex-restricted path** (no handler matches, so Spring's normal not-found path applies):
   ```java
   @PutMapping("/{id}/steps/{step:personal-info|income|documents}")
   ```
   I did not measure this. My inference is that it falls through to `NoResourceFoundException`, which is 404 and handled by `handleNoResourceFoundException`, and it should be verified with a `@WebMvcTest`. The downside is that the slug list is duplicated in an annotation, though a constant `String` can hold it.
2. **Remap the type mismatch** in the advice (see Q3 code, `handleTypeMismatch`): when `ex instanceof MethodArgumentTypeMismatchException m && m.getRequiredType() == Step.class`, return 404 `ProblemDetail` with `type=/problems/unknown-step` and `allowedSteps`.

#### A.3 Payload DTOs, shared by both options (illustrative)

```java
package com.example.loan.workflow.payload;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** ILLUSTRATIVE. Sealed: the compiler knows every payload type. */
public sealed interface StepPayload
        permits PersonalInfoPayload, IncomePayload, DocumentsPayload, ConfirmPayload, CancelPayload {}

public record PersonalInfoPayload(
        @NotBlank @Size(max = 100) String firstName,
        @NotBlank @Size(max = 100) String lastName,
        @NotNull @Past LocalDate dateOfBirth,
        @NotBlank @Pattern(regexp = "\\d{13}") String nationalId) implements StepPayload {}

public record IncomePayload(
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal monthlyIncome,
        @NotBlank String employerName,
        @NotNull EmploymentType employmentType) implements StepPayload {
    public enum EmploymentType { SALARIED, SELF_EMPLOYED, CONTRACT }
}

public record DocumentsPayload(
        @NotEmpty @Size(max = 10) List<@Valid DocumentRef> documents) implements StepPayload {
    public record DocumentRef(@NotBlank String documentId, @NotNull DocType type) {}
    public enum DocType { ID_CARD, PAYSLIP, BANK_STATEMENT }
}

public record ConfirmPayload(@AssertTrue boolean termsAccepted) implements StepPayload {}

public record CancelPayload(@NotBlank @Size(max = 500) String reason) implements StepPayload {}
```

#### A.4 Generic controller: `JsonNode`, then typed payload, then programmatic validation (illustrative)

```java
package com.example.loan.web;

import com.example.loan.workflow.*;
import com.example.loan.workflow.payload.StepPayload;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/loan-applications")
class LoanStepController {

    private final LoanWorkflowService workflow;
    private final StepHandlerRegistry registry;   // knows payloadType() per Step
    private final JsonMapper jsonMapper;          // Boot 4 auto-configures a Jackson 3 JsonMapper bean
    private final Validator validator;            // jakarta.validation.Validator (Boot's LocalValidatorFactoryBean)

    LoanStepController(LoanWorkflowService workflow, StepHandlerRegistry registry,
                       JsonMapper jsonMapper, Validator validator) {
        this.workflow = workflow; this.registry = registry;
        this.jsonMapper = jsonMapper; this.validator = validator;
    }

    @PutMapping(path = "/{id}/steps/{step}", consumes = "application/json")
    ResponseEntity<StepResult> submitStep(@PathVariable UUID id,
                                          @PathVariable Step step,                 // StepSlugConverter
                                          @RequestHeader(name = "If-Match", required = false) String ifMatch,
                                          @RequestHeader(name = "Idempotency-Key", required = false) String idemKey,
                                          @RequestBody JsonNode body) {
        StepPayload payload = readAndValidate(step, body);
        long expectedVersion = ETags.requireVersion(ifMatch);           // 428 / 412 handling, see Q3
        StepResult result = workflow.apply(new WorkflowCommand(id, step, payload, expectedVersion,
                IdempotencyKeys.orDerive(idemKey, id, step, body)));
        return ResponseEntity.ok().eTag(ETags.of(result.version())).body(result);
    }

    private StepPayload readAndValidate(Step step, JsonNode body) {
        Class<? extends StepPayload> type = registry.payloadType(step);
        final StepPayload payload;
        try {
            payload = jsonMapper.treeToValue(body, type);               // Jackson 3: unchecked JacksonException
        } catch (JacksonException e) {
            throw new PayloadUnreadableException(step, e);              // -> 400 problem+json with pointer
        }
        Set<ConstraintViolation<StepPayload>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            throw new PayloadValidationException(step, violations);     // -> 400 (or 422) with errors[]
        }
        return payload;
    }
}
```

#### A.5 Alternative: a custom `HandlerMethodArgumentResolver` (illustrative)

This keeps controllers clean and reuses the same reader/validator.

```java
@Target(ElementType.PARAMETER) @Retention(RetentionPolicy.RUNTIME)
public @interface StepBody {}   // use INSTEAD of @RequestBody

final class StepBodyArgumentResolver implements HandlerMethodArgumentResolver {
    private final StepPayloadReader reader;   // wraps treeToValue + Validator from A.4
    private final JsonMapper jsonMapper;
    StepBodyArgumentResolver(StepPayloadReader reader, JsonMapper jsonMapper) { this.reader = reader; this.jsonMapper = jsonMapper; }

    @Override public boolean supportsParameter(MethodParameter p) {
        return p.hasParameterAnnotation(StepBody.class) && StepPayload.class.isAssignableFrom(p.getParameterType());
    }

    @Override @SuppressWarnings("unchecked")
    public Object resolveArgument(MethodParameter p, ModelAndViewContainer mav,
                                  NativeWebRequest req, WebDataBinderFactory binders) throws Exception {
        Map<String, String> vars = (Map<String, String>) req.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        Step step = Step.fromSlug(vars.get("step")).orElseThrow(() -> new UnknownStepException(vars.get("step")));
        HttpServletRequest servlet = req.getNativeRequest(HttpServletRequest.class);
        JsonNode node = jsonMapper.readTree(servlet.getInputStream());
        return reader.readAndValidate(step, node);
    }
}
// register: WebMvcConfigurer#addArgumentResolvers(resolvers -> resolvers.add(new StepBodyArgumentResolver(...)))
```

`RequestBodyAdvice` is a poor fit here. `RequestBodyAdvice.beforeBodyRead`/`afterBodyRead` run around an `@RequestBody` read whose target type is already fixed by the method signature, so it cannot switch the target class per path variable. Using it means reading as `JsonNode`/`Object` anyway. This is an inference from the `RequestBodyAdvice` contract and was not tested here.

#### A.6 Alternative: concrete per-step methods plus a generic fallback (illustrative)

```java
@PutMapping("/{id}/steps/income")          // concrete wins over /{id}/steps/{step}  (E1)
ResponseEntity<StepResult> income(@PathVariable UUID id,
                                  @RequestHeader("If-Match") String ifMatch,
                                  @Valid @RequestBody IncomePayload body) {   // normal MethodArgumentNotValidException path
    return submit(id, Step.INCOME, body, ifMatch);
}
@PutMapping("/{id}/steps/personal-info")
ResponseEntity<StepResult> personalInfo(@PathVariable UUID id, @RequestHeader("If-Match") String ifMatch,
                                        @Valid @RequestBody PersonalInfoPayload body) { return submit(id, Step.PERSONAL_INFO, body, ifMatch); }
// ...one per step; the generic {step} method can be removed so unknown steps yield 404 naturally.
```

Concrete methods give typed OpenAPI schemas per step and use the standard `@Valid` → `MethodArgumentNotValidException` path. The cost is N small methods, which is usually fine for five steps.

#### A.7 Pitfalls specific to Option A
1. **Case-sensitive default conversion.** `income` gives 400, as measured. Always register a slug converter, or use concrete paths.
2. **Default status for an unknown step is 400, not 404.** A missing resource in the path normally warrants 404, so add a remap or a regex pattern.
3. **`@RequestBody JsonNode` loses `@Valid` and typed OpenAPI.** You must validate programmatically. You must also document a `oneOf` schema per path manually, or switch to concrete methods (A.6).
4. **Unknown fields are silently accepted** under Boot defaults (measured). For command APIs, consider `spring.jackson.deserialization.fail-on-unknown-properties=true`, or a stricter `JsonMapper` used only in `treeToValue`. Property name per Boot convention is **[unverified for Boot 4.1]**.
5. **PUT + CONFIRM/CANCEL.** RFC 9110 defines PUT as idempotent. "Submit income data" can reasonably be a replaceable sub-resource, but CONFIRM and CANCEL are commands, not state replacements. Map them to `POST /{id}/confirmation` and `POST /{id}/cancellation`, or require an `Idempotency-Key` so retries are safe.
6. **Exception wrapping.** A custom converter exception is wrapped in `ConversionFailedException` inside `MethodArgumentTypeMismatchException`, so inspect `getRequiredType()`, not the message.
7. **Two places define steps** (enum + regex/concrete paths). Add a startup check that every `Step` has a handler (see Q3 registry).

### Gaps
- I did not measure the exact behaviour of a regex-restricted `{step:...}` pattern on mismatch (404 via `NoResourceFoundException` is inferred).
- I did not re-fetch the `WebMvcConfigurer`/`RequestBodyAdvice` Javadoc text this session.
- I did not confirm the Boot 4.1 `spring.jackson.deserialization.*` property naming under Jackson 3 from Boot docs.

---

## Q2. Option B: `POST /loan-applications/{id}/actions` with `{ "action": "...", "data": {...} }`. Jackson 3 polymorphism, sealed types, errors, `@Valid` cascading and exhaustive `switch`

### Takeaway
There are two working shapes, and both were measured on Jackson 3.1.8.

- **(B1) Flat polymorphic root (preferred).** `@JsonTypeInfo(use = NAME, include = PROPERTY, property = "action")` sits on a `sealed interface ActionCommand`. Each record subtype has its own typed `data` field. The wire shape `{action, data}` stays exactly the same, the controller gets a sealed type for an exhaustive `switch`, and `@Valid` cascades into `data`.
- **(B2) Envelope record.** `{String action; ActionData data}` with `include = EXTERNAL_PROPERTY, property = "action"` placed **on the `data` field**. This also works regardless of property order, and `action` is still bound into the record.

Jackson 3 **does auto-detect permitted subtypes of sealed types** without `@JsonSubTypes`. This came from jackson-databind PR #5025, merged for 3.0, and I confirmed it by experiment.

An unknown or missing `action` becomes `HttpMessageNotReadableException`, which maps to **400** by default. Its cause is `tools.jackson.databind.exc.InvalidTypeIdException` (`getTypeId()`, `getBaseType()`), which you can turn into a richer 400/422 problem.

### Cited Findings

**Sealed-type subtype auto-detection in Jackson 3**
- jackson-databind PR #5025, "Add support for automatic detection of subtypes (like `@JsonSubTypes`) from Java 17 sealed types":
  - It was merged into `master` (3.x) on 2025-03-18, with the 3.0 label and the 3.0.0-rc2 milestone.
  - It is implemented in `JacksonAnnotationIntrospector.findSubtypes` using the `permits` clause, and fixes issue #3281.

  — [Vendor/Tool docs: jackson-databind PR #5025](https://github.com/FasterXML/jackson-databind/pull/5025)
- The earlier PR #3549 (targeting 2.14) was closed unmerged ("No plans to merge in its current form"). In 2.x you need `@JsonSubTypes` or the third-party `jackson-modules-java-17-sealed-classes` module. — [Vendor/Tool docs: jackson-databind PR #3549](https://github.com/FasterXML/jackson-databind/pull/3549)
- Measured on Jackson 3.1.8: a `sealed interface NoSubtypes permits NsA, NsB` carries `@JsonTypeInfo(use = NAME, property = "action")` and no `@JsonSubTypes`.
  - With `@JsonTypeName("A")` on `NsA`, `{"action":"A",...}` deserialized to `NsA`.
  - `"NsB"` failed with `Could not resolve type id 'NsB' … known type ids = [A, B]`, so `@JsonTypeName` overrides the default.
  - Without `@JsonTypeName`, ids default to the **simple class name** (`{"action":"NnA"}` → `NnA`).

  — [Local experiment E1/E2]
- Annotations remain in `com.fasterxml.jackson.annotation` (jackson-annotations 2.20 line) even with Jackson 3. — [Vendor/Tool docs: Migrating to Jackson 3](https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md)

**EXTERNAL_PROPERTY semantics**
- `JsonTypeInfo.As.EXTERNAL_PROPERTY` puts the type id in a property at the level of the *containing* object, as a sibling of the annotated property. It is only usable on properties, not on types. — [Vendor/Tool docs: JsonTypeInfo.As Javadoc](https://javadoc.io/doc/com.fasterxml.jackson.core/jackson-annotations/latest/com/fasterxml/jackson/annotation/JsonTypeInfo.As.html) (Javadoc not re-fetched this session; behaviour below measured)
- Measured on `record ActionEnvelope(@NotNull String action, @Valid @NotNull @JsonTypeInfo(use=NAME, include=EXTERNAL_PROPERTY, property="action") @JsonSubTypes({...}) ActionData data)`. — [Local experiment E1]

  | Body | Result |
  |---|---|
  | `{"action":"SUBMIT_INCOME","data":{"monthlyIncome":50000}}` | 200, `action` bound **and** `data` is `IncomeData` |
  | `{"data":{...},"action":"SUBMIT_INCOME"}` (order swapped) | 200 (buffering works) |
  | `data.monthlyIncome = -1` | 400 `MethodArgumentNotValidException`, field `data.monthlyIncome` (cascade works) |
  | `"action":"FLY"` | 400 `HttpMessageNotReadableException`: `Could not resolve type id 'FLY' as a subtype of ActionData: known type ids = [CONFIRM, SUBMIT_INCOME] (for POJO property 'data')` |
  | no `data` | 400: `Missing property 'data' for external type id 'action'` |
  | no `action` | 400: `Missing external type id property 'action'` |

**Flat polymorphic root, PROPERTY + per-subtype `data`**
- Measured on `sealed interface ActionCommand permits SubmitIncome, Confirm` with `@JsonTypeInfo(use=NAME, include=PROPERTY, property="action")`, `@JsonTypeName("SUBMIT_INCOME") record SubmitIncome(@Valid @NotNull IncomeData data)` and the controller `@Valid @RequestBody ActionCommand cmd` with an exhaustive record-pattern `switch`. — [Local experiment E4]

  | Body | Result |
  |---|---|
  | valid, `action` first | 200 |
  | valid, `action` **last** | 200 |
  | `monthlyIncome:-5` | 400 `MethodArgumentNotValidException` on `data.monthlyIncome` (the root is polymorphic, and `@Valid` on the parameter validates the runtime subtype) |
  | `"action":"submit_income"` (lowercase) | 400: `Could not resolve type id 'submit_income' … known type ids = [CONFIRM, SUBMIT_INCOME]`, so type ids are **case-sensitive** |
  | no `action` | 400: `Could not resolve subtype of [simple type, class exp.ActionCommand]: missing type id property 'action'` |

- With problem details enabled, both message-read failures render only `{"detail":"Failed to read request","status":400,"title":"Bad Request",...}`. Validation failures render `{"detail":"Invalid request content.",...}` with **no field list**. You must override the handlers to expose `errors[]`. — [Local experiment E2/E4]
- `tools.jackson.databind.exc.InvalidTypeIdException extends MismatchedInputException` exposes `getTypeId()` and `getBaseType()` in 3.1.8. — [Local experiment: javap jackson-databind 3.1.8]

**Default status mapping**
- Spring's `DefaultHandlerExceptionResolver`/`ResponseEntityExceptionHandler` map `HttpMessageNotReadableException`, `MethodArgumentNotValidException` and `TypeMismatchException` to 400. — [Official docs: DefaultHandlerExceptionResolver Javadoc](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/web/servlet/mvc/support/DefaultHandlerExceptionResolver.html) (table not re-fetched; 400s confirmed in [Local experiment E1–E4])
- In spring-web 7.0.11, `HttpStatus.UNPROCESSABLE_CONTENT` exists, and `HttpStatus.UNPROCESSABLE_ENTITY` is marked **deprecated**. Use `UNPROCESSABLE_CONTENT` if you choose 422. — [Local experiment: javap spring-web 7.0.11]

### Inferences

#### B.1 Recommended: flat polymorphic sealed command (illustrative; the shape was verified in E4)

```java
package com.example.loan.web.action;

import com.example.loan.workflow.Step;
import com.example.loan.workflow.payload.*;
import com.fasterxml.jackson.annotation.JsonTypeInfo;   // annotations stay com.fasterxml in Jackson 3
import com.fasterxml.jackson.annotation.JsonTypeName;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * ILLUSTRATIVE. Wire format: { "action": "SUBMIT_INCOME", "data": { ... } }.
 * No @JsonSubTypes needed on Jackson 3 (sealed permits auto-detected, PR #5025); keep @JsonTypeName for stable ids.
 * Optional: add @JsonSubTypes anyway for explicitness / OpenAPI generators that don't understand sealed types.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "action")
public sealed interface ActionCommand
        permits SubmitPersonalInfo, SubmitIncome, SubmitDocuments, Confirm, Cancel {

    Step step();
    StepPayload payload();

    @JsonTypeName("SUBMIT_PERSONAL_INFO")
    record SubmitPersonalInfo(@Valid @NotNull PersonalInfoPayload data) implements ActionCommand {
        public Step step() { return Step.PERSONAL_INFO; }  public StepPayload payload() { return data; }
    }
    @JsonTypeName("SUBMIT_INCOME")
    record SubmitIncome(@Valid @NotNull IncomePayload data) implements ActionCommand {
        public Step step() { return Step.INCOME; }         public StepPayload payload() { return data; }
    }
    @JsonTypeName("SUBMIT_DOCUMENTS")
    record SubmitDocuments(@Valid @NotNull DocumentsPayload data) implements ActionCommand {
        public Step step() { return Step.DOCUMENTS; }      public StepPayload payload() { return data; }
    }
    @JsonTypeName("CONFIRM")
    record Confirm(@Valid @NotNull ConfirmPayload data) implements ActionCommand {
        public Step step() { return Step.CONFIRM; }        public StepPayload payload() { return data; }
    }
    @JsonTypeName("CANCEL")
    record Cancel(@Valid @NotNull CancelPayload data) implements ActionCommand {
        public Step step() { return Step.CANCEL; }         public StepPayload payload() { return data; }
    }
}
```

**Caveat [unverified].** I did not test whether Jackson treats the interface methods `step()`/`payload()` as serializable properties when you *serialize* an `ActionCommand`, for example in an audit log. If you serialize these, annotate them `@JsonIgnore`. Deserialization is unaffected because records bind through the canonical constructor.

```java
@RestController
@RequestMapping("/loan-applications")
class LoanActionController {
    private final LoanWorkflowService workflow;
    LoanActionController(LoanWorkflowService workflow) { this.workflow = workflow; }

    @PostMapping(path = "/{id}/actions", consumes = "application/json")
    ResponseEntity<StepResult> act(@PathVariable UUID id,
                                   @RequestHeader(name = "If-Match", required = false) String ifMatch,
                                   @RequestHeader(name = "Idempotency-Key") String idemKey,   // POST: require it
                                   @Valid @RequestBody ActionCommand cmd) {
        // Java 21 exhaustive switch over a sealed hierarchy: adding a new permitted record breaks compilation here.
        Step step = switch (cmd) {
            case ActionCommand.SubmitPersonalInfo c -> Step.PERSONAL_INFO;
            case ActionCommand.SubmitIncome c       -> Step.INCOME;
            case ActionCommand.SubmitDocuments c    -> Step.DOCUMENTS;
            case ActionCommand.Confirm c            -> Step.CONFIRM;
            case ActionCommand.Cancel c             -> Step.CANCEL;
        };  // (equivalent to cmd.step(); the switch is shown to demonstrate exhaustiveness without `default`)
        StepResult r = workflow.apply(new WorkflowCommand(id, step, cmd.payload(),
                ETags.requireVersion(ifMatch), idemKey));
        return ResponseEntity.ok().eTag(ETags.of(r.version())).body(r);
    }
}
```

#### B.2 Alternative: envelope with `EXTERNAL_PROPERTY` (illustrative; verified in E1)

```java
public record ActionEnvelope(
        @NotNull String action,                         // bound as a normal property as well (measured)
        @Valid @NotNull
        @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXTERNAL_PROPERTY, property = "action")
        @JsonSubTypes({                                 // needed: StepPayload ids must be action names, not class names
            @JsonSubTypes.Type(value = PersonalInfoPayload.class, name = "SUBMIT_PERSONAL_INFO"),
            @JsonSubTypes.Type(value = IncomePayload.class,       name = "SUBMIT_INCOME"),
            @JsonSubTypes.Type(value = DocumentsPayload.class,    name = "SUBMIT_DOCUMENTS"),
            @JsonSubTypes.Type(value = ConfirmPayload.class,      name = "CONFIRM"),
            @JsonSubTypes.Type(value = CancelPayload.class,       name = "CANCEL")})
        StepPayload data) {}
```

Downsides of B.2:
- The `action` string and the `data` type are bound separately, so you still need `Step.fromAction(action)`.
- A `ConfirmPayload` that is `{}`-shaped can deserialize for the wrong action only if two ids map to the same class.
- Sealed auto-detection would use the *class* name. For B.2 you must keep `@JsonSubTypes` (or `@JsonTypeName` on each payload) because the ids are action names. That couples the payload DTOs to Option B naming, which B.1 avoids.

#### B.3 Pitfalls specific to Option B
1. **Type ids are case-sensitive** (measured). Document the exact enum-like strings and return the allowed ids in the error (`known type ids = [...]` is in the Jackson message, but don't leak raw Jackson messages; build the list from `Step.values()`).
2. **Default error bodies are useless** ("Failed to read request" / "Invalid request content."). Override `handleHttpMessageNotReadable` and `handleMethodArgumentNotValid` (Q3).
3. **Unknown `action` is a parse error, not a business error.** It surfaces as 400 before your transition table runs. If you want "valid action, wrong state" to differ from "nonexistent action", the transition check (409) is what does it, so keep both.
4. **`@JsonTypeInfo` on a sealed type without `@JsonTypeName`** exposes Java class names (`SubmitIncome`) as the public API contract (measured: default id = simple class name). Always set `@JsonTypeName`.
5. **OpenAPI**: springdoc must render `oneOf` + `discriminator`. Whether it understands sealed-without-`@JsonSubTypes` is **[unverified]**, so keeping explicit `@JsonSubTypes` is the safe choice for docs.
6. **POST is not idempotent**, so require `Idempotency-Key` (see Q3). The IETF draft is [draft-ietf-httpapi-idempotency-key-header](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/) [Official docs, IETF Internet-Draft, not an RFC; not re-fetched this session].
7. **Unknown properties inside `data` are ignored by default** (measured E3), the same as Option A.

### Gaps
- I did not verify whether `@JsonTypeInfo(include = EXISTING_PROPERTY)` with a record component `action` behaves identically in 3.1.8. It is expected to need `visible = true` to populate the component, but I did not test it.
- I did not verify springdoc-openapi's handling of Jackson 3 sealed auto-detection.

---

## Q3. Shared pipeline: handler registry, transition table, idempotency, If-Match/@Version (412/428), optimistic-lock mapping, and `@ControllerAdvice` vs Boot problem details

### Takeaway
- **Handlers.** Build an `EnumMap<Step, StepHandler<?>>` from all `StepHandler` beans, fail fast on duplicates or missing steps, and do the unchecked-to-checked cast once in a private generic helper (`payloadType().cast(..)`).
- **Version check.** Do it twice: compare the client's `If-Match` against the loaded `@Version` (gives a deterministic 412), and let JPA's flush-time check catch races (`ObjectOptimisticLockingFailureException`, also mapped to 412 or 409). A missing `If-Match` gives 428.
- **Error handling.** Extend `ResponseEntityExceptionHandler` in your own `@RestControllerAdvice`. Boot's auto-configured `ProblemDetailsExceptionHandler` is `@ConditionalOnMissingBean(ResponseEntityExceptionHandler.class)` and `@Order(0)`, so yours replaces it.

### Cited Findings
- Boot 4.1.3 `WebMvcAutoConfiguration$ProblemDetailsErrorHandlingConfiguration` is `@ConditionalOnBooleanProperty("spring.mvc.problemdetails.enabled")`, and its `ProblemDetailsExceptionHandler` bean (a `@ControllerAdvice`) is `@ConditionalOnMissingBean(ResponseEntityExceptionHandler.class)` + `@Order(0)`. — [Local experiment: javap spring-boot-webmvc 4.1.3]
- Spring docs: in Boot, `spring.mvc.problemdetails.enabled` auto-configures a `ResponseEntityExceptionHandler`, and a custom advice must be ordered ahead of it (its order is 0). — [Official docs: Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)
- `ProblemDetail` extension members: `pd.setProperty("orderId", 42L)` is rendered top-level because "Spring Framework registers `ProblemDetailJacksonMixin` that ensures this 'properties' `Map` is unwrapped". `ResponseEntityExceptionHandler` handles any `ErrorResponseException`. Message codes are `problemDetail.title.<FQCN>`, `problemDetail.type.<FQCN>` and `problemDetail.<FQCN>`. — [Official docs: Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)
- "As of 7.1, the `ProblemDetail` instance field is no longer set to the request path." — [Official docs: Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html). **But** the local Boot 4.1.3 BOM pins `spring-framework.version` **7.0.11**, and measured responses *did* include `"instance":"/apps/1/steps/foo"`. — [Local experiment E2; `spring-boot-dependencies-4.1.3.pom`]. **Conflict to flag:** set `instance` explicitly in your advice if clients rely on it, so it survives a move to Framework 7.1.
- `ObjectOptimisticLockingFailureException` lives in `org.springframework.orm`. Its hierarchy is `DataAccessException` → `TransientDataAccessException` → `ConcurrencyFailureException` → `OptimisticLockingFailureException` → `ObjectOptimisticLockingFailureException`. Its subclass is `org.springframework.orm.jpa.JpaOptimisticLockingFailureException`, and it offers `getPersistentClassName()` and `getIdentifier()`. — [Official docs: ObjectOptimisticLockingFailureException Javadoc (Framework 7.1.0)](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/orm/ObjectOptimisticLockingFailureException.html)
- The Boot 4.1.3 BOM pins `spring-data-bom` **2026.0.3**. — [Local experiment: `spring-boot-dependencies-4.1.3.pom`]
- Conditional requests: "For conditional `POST`, `PUT`, and `DELETE`, you can instead set the response to 412 (PRECONDITION_FAILED), to prevent concurrent modification." — [Official docs: Spring MVC HTTP Caching](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-caching.html)
- Measured `WebRequest.checkNotModified("\"7\"")` on a PUT. — [Local experiment E3]

  | Request | Status |
  |---|---|
  | `If-Match: "7"` | 200 (handler proceeds) |
  | `If-Match: "6"` | **412**, empty body |
  | no `If-Match` | 200 (no precondition enforced) |

  So the built-in helper does evaluate `If-Match` for unsafe methods, but it **cannot require** the header and gives no problem+json body.
- 412 Precondition Failed and the `If-Match` semantics (strong comparison) — [Official docs: RFC 9110 §13.1.1 If-Match](https://www.rfc-editor.org/rfc/rfc9110#field.if-match), [RFC 9110 §15.5.13 412](https://www.rfc-editor.org/rfc/rfc9110#status.412). 428 Precondition Required, for when the origin requires conditional requests — [Official docs: RFC 6585 §3](https://www.rfc-editor.org/rfc/rfc6585#section-3). ProblemDetail format — [Official docs: RFC 9457](https://www.rfc-editor.org/rfc/rfc9457).
- `HttpStatus.PRECONDITION_FAILED`, `PRECONDITION_REQUIRED` and `UNPROCESSABLE_CONTENT` exist in spring-web 7.0.11, and `UNPROCESSABLE_ENTITY` is deprecated. — [Local experiment: javap spring-web 7.0.11]
- Spring Modulith's event publication registry writes a log entry per transactional listener "as part of the original business transaction", marks it completed on listener success, and leaves it incomplete on failure. — [Official docs: Spring Modulith Events](https://docs.spring.io/spring-modulith/reference/events.html)

### Inferences

#### S.1 Handler SPI and registry (illustrative)

```java
package com.example.loan.workflow;

/** ILLUSTRATIVE. One bean per Step. P is the payload type this handler accepts. */
public interface StepHandler<P extends StepPayload> {
    Step step();
    Class<P> payloadType();
    /** Mutate the aggregate; return process variables to send to Camunda (keep them minimal, no PII dumps). */
    Map<String, Object> apply(LoanApplication app, P payload);
}

@Component
class IncomeStepHandler implements StepHandler<IncomePayload> {
    public Step step() { return Step.INCOME; }
    public Class<IncomePayload> payloadType() { return IncomePayload.class; }
    public Map<String, Object> apply(LoanApplication app, IncomePayload p) {
        app.recordIncome(p.monthlyIncome(), p.employerName(), p.employmentType());
        return Map.of("monthlyIncome", p.monthlyIncome(), "employmentType", p.employmentType().name());
    }
}

@Component
public class StepHandlerRegistry {
    private final Map<Step, StepHandler<?>> handlers;

    StepHandlerRegistry(List<StepHandler<?>> beans) {
        Map<Step, StepHandler<?>> m = new EnumMap<>(Step.class);
        for (StepHandler<?> h : beans) {
            if (m.putIfAbsent(h.step(), h) != null) {
                throw new IllegalStateException("Duplicate StepHandler for " + h.step());
            }
        }
        EnumSet<Step> missing = EnumSet.allOf(Step.class);
        missing.removeAll(m.keySet());
        if (!missing.isEmpty()) throw new IllegalStateException("No StepHandler for " + missing);  // fail fast at startup
        this.handlers = Collections.unmodifiableMap(m);
    }

    public Class<? extends StepPayload> payloadType(Step step) { return handlers.get(step).payloadType(); }

    public Map<String, Object> dispatch(Step step, StepPayload payload, LoanApplication app) {
        return invoke(handlers.get(step), payload, app);
    }

    // Capture helper: binds the wildcard to P once; Class.cast gives a checked ClassCastException instead of heap pollution.
    private static <P extends StepPayload> Map<String, Object> invoke(StepHandler<P> h, StepPayload payload, LoanApplication app) {
        return h.apply(app, h.payloadType().cast(payload));
    }
}
```

#### S.2 Transition table (illustrative)

```java
public enum ApplicationStatus { DRAFT, PERSONAL_INFO_DONE, INCOME_DONE, DOCUMENTS_DONE, SUBMITTED, CANCELLED }

final class TransitionTable {
    private static final Map<ApplicationStatus, Set<Step>> ALLOWED = new EnumMap<>(Map.of(
        ApplicationStatus.DRAFT,              EnumSet.of(Step.PERSONAL_INFO, Step.CANCEL),
        ApplicationStatus.PERSONAL_INFO_DONE, EnumSet.of(Step.PERSONAL_INFO, Step.INCOME, Step.CANCEL),     // re-submit allowed
        ApplicationStatus.INCOME_DONE,        EnumSet.of(Step.INCOME, Step.DOCUMENTS, Step.CANCEL),
        ApplicationStatus.DOCUMENTS_DONE,     EnumSet.of(Step.DOCUMENTS, Step.CONFIRM, Step.CANCEL),
        ApplicationStatus.SUBMITTED,          EnumSet.noneOf(Step.class),
        ApplicationStatus.CANCELLED,          EnumSet.noneOf(Step.class)));

    static Set<Step> allowed(ApplicationStatus s) { return ALLOWED.getOrDefault(s, Set.of()); }

    static ApplicationStatus next(ApplicationStatus s, Step step) {
        return switch (step) {
            case PERSONAL_INFO -> ApplicationStatus.PERSONAL_INFO_DONE.ordinal() > s.ordinal() ? ApplicationStatus.PERSONAL_INFO_DONE : s;
            case INCOME        -> ApplicationStatus.INCOME_DONE.ordinal() > s.ordinal() ? ApplicationStatus.INCOME_DONE : s;
            case DOCUMENTS     -> ApplicationStatus.DOCUMENTS_DONE;
            case CONFIRM       -> ApplicationStatus.SUBMITTED;
            case CANCEL        -> ApplicationStatus.CANCELLED;
        };
    }
}
```

`allowedActions` (Option B names) or `allowedSteps` (Option A slugs) should be returned in `GET /loan-applications/{id}` and in the 409 problem. This lets the UI drive the wizard from server state.

#### S.3 Application service: the pipeline (illustrative)

```java
public record WorkflowCommand(UUID applicationId, Step step, StepPayload payload,
                              long expectedVersion, String idempotencyKey) {}
public record StepResult(UUID applicationId, ApplicationStatus status, long version, Set<String> allowedActions) {}
public record LoanStepCompleted(UUID eventId, UUID applicationId, Step step,
                                Map<String, Object> variables, Instant occurredAt) {}   // outbox event

@Service
public class LoanWorkflowService {
    private final LoanApplicationRepository repo;       // JPA, entity has @Version long version
    private final IdempotencyRepository idempotency;    // table: key (PK/unique), application_id, request_hash, response_json
    private final AuditRepository audit;
    private final StepHandlerRegistry registry;
    private final ApplicationEventPublisher events;     // Spring Modulith registry persists publications in this TX

    // constructor omitted

    @Transactional
    public StepResult apply(WorkflowCommand cmd) {
        // 1) Idempotency: replay the stored result for the same key + same request; 422/409 if key reused with different body
        var prior = idempotency.findByKey(cmd.idempotencyKey());
        if (prior.isPresent()) return prior.get().replay(cmd);       // throws IdempotencyKeyMismatchException on hash mismatch

        // 2) Load + If-Match vs @Version (deterministic 412 before doing any work)
        LoanApplication app = repo.findById(cmd.applicationId())
                .orElseThrow(() -> new ApplicationNotFoundException(cmd.applicationId()));   // 404
        if (app.getVersion() != cmd.expectedVersion()) {
            throw new VersionMismatchException(app.getId(), cmd.expectedVersion(), app.getVersion()); // 412
        }

        // 3) Transition table
        Set<Step> allowed = TransitionTable.allowed(app.getStatus());
        if (!allowed.contains(cmd.step())) {
            throw new StepNotAllowedException(app.getStatus(), cmd.step(), allowed);       // 409
        }

        // 4) Per-step handler (domain mutation) + status transition
        Map<String, Object> vars = registry.dispatch(cmd.step(), cmd.payload(), app);
        app.transitionTo(TransitionTable.next(app.getStatus(), cmd.step()));

        // 5) Audit (same TX)
        audit.save(AuditEntry.of(app.getId(), cmd.step(), cmd.idempotencyKey(), Instant.now()));

        // 6) Outbox: Modulith writes an event_publication row in THIS transaction
        events.publishEvent(new LoanStepCompleted(UUID.randomUUID(), app.getId(), cmd.step(), vars, Instant.now()));

        // 7) Flush to bump @Version now (races -> ObjectOptimisticLockingFailureException inside this call)
        repo.saveAndFlush(app);
        StepResult result = new StepResult(app.getId(), app.getStatus(), app.getVersion(),
                TransitionTable.allowed(app.getStatus()).stream().map(Step::action).collect(Collectors.toSet()));
        idempotency.save(IdempotencyRecord.of(cmd, result));   // unique key; concurrent duplicate -> DataIntegrityViolationException
        return result;
    }
}
```

#### S.4 ETag helpers (illustrative)

```java
final class ETags {
    static String of(long version) { return "\"" + version + "\""; }

    /** RFC 9110 If-Match uses strong comparison: reject weak validators (W/"..."). */
    static long requireVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) throw new PreconditionRequiredException();          // 428
        String v = ifMatch.trim();
        if (v.equals("*") || v.startsWith("W/") || v.contains(",")) throw new InvalidIfMatchException(v); // 400 (or 412)
        if (v.length() < 3 || v.charAt(0) != '"' || v.charAt(v.length() - 1) != '"') throw new InvalidIfMatchException(v);
        try { return Long.parseLong(v.substring(1, v.length() - 1)); }
        catch (NumberFormatException e) { throw new VersionMismatchException(null, -1, -1); }           // unknown tag -> 412
    }
}
```

#### S.5 Exceptions as `ErrorResponseException`, plus the advice (illustrative)

```java
/** ILLUSTRATIVE. Extending ErrorResponseException => ResponseEntityExceptionHandler renders them automatically. */
public class StepNotAllowedException extends ErrorResponseException {
    public StepNotAllowedException(ApplicationStatus status, Step step, Set<Step> allowed) {
        super(HttpStatus.CONFLICT, problem(status, step, allowed), null);
    }
    private static ProblemDetail problem(ApplicationStatus status, Step step, Set<Step> allowed) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Step " + step + " is not allowed while application is " + status);
        pd.setType(URI.create("https://api.example.com/problems/step-not-allowed"));
        pd.setTitle("Step not allowed");
        pd.setProperty("currentStatus", status);
        pd.setProperty("allowedActions", allowed.stream().map(Step::action).sorted().toList());
        return pd;
    }
}
// VersionMismatchException -> 412, PreconditionRequiredException -> 428, ApplicationNotFoundException -> 404 (same pattern)
```

```java
package com.example.loan.web;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import tools.jackson.databind.exc.InvalidTypeIdException;
import tools.jackson.core.JacksonException;

/**
 * ILLUSTRATIVE. Being a ResponseEntityExceptionHandler bean makes Boot's ProblemDetailsExceptionHandler back off
 * (@ConditionalOnMissingBean(ResponseEntityExceptionHandler.class), verified by javap). @Order is belt-and-braces.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    // Option A: unknown {step} -> 404 instead of default 400
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
                                                        HttpStatusCode status, WebRequest request) {
        if (ex instanceof MethodArgumentTypeMismatchException m && m.getRequiredType() == Step.class) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Unknown step '" + m.getValue() + "'");
            pd.setType(URI.create("https://api.example.com/problems/unknown-step"));
            pd.setProperty("allowedSteps", Arrays.stream(Step.values()).map(Step::slug).toList());
            return handleExceptionInternal(ex, pd, headers, HttpStatus.NOT_FOUND, request);
        }
        return super.handleTypeMismatch(ex, headers, status, request);
    }

    // @Valid failures (Option B, Option A concrete methods) -> errors[] with JSON pointers
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        ProblemDetail pd = ex.getBody();                                   // already a 400 ProblemDetail
        pd.setType(URI.create("https://api.example.com/problems/validation"));
        pd.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> Map.of("pointer", "/" + fe.getField().replace('.', '/').replaceAll("\\[(\\d+)]", "/$1"),
                                  "code", String.valueOf(fe.getCode()),
                                  "message", String.valueOf(fe.getDefaultMessage())))
                .toList());
        return handleExceptionInternal(ex, pd, headers, status, request);
    }

    // Option B: unknown/missing "action" and malformed JSON
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        if (ex.getCause() instanceof InvalidTypeIdException tid) {
            pd.setType(URI.create("https://api.example.com/problems/unknown-action"));
            pd.setTitle("Unknown or missing action");
            pd.setDetail(tid.getTypeId() == null ? "Property 'action' is required" : "Unknown action '" + tid.getTypeId() + "'");
            pd.setProperty("allowedActions", Arrays.stream(Step.values()).map(Step::action).toList());
        } else if (ex.getCause() instanceof JacksonException je) {
            pd.setType(URI.create("https://api.example.com/problems/malformed-body"));
            pd.setDetail("Malformed request body");
            pd.setProperty("pointer", "/" + je.getPath().stream()
                    .map(r -> r.getPropertyName() != null ? r.getPropertyName() : String.valueOf(r.getIndex()))
                    .collect(Collectors.joining("/")));                     // never echo raw Jackson messages to clients
        }
        return handleExceptionInternal(ex, pd, headers, HttpStatus.BAD_REQUEST, request);
    }

    // Option A programmatic validation
    @ExceptionHandler(PayloadValidationException.class)
    ProblemDetail payloadInvalid(PayloadValidationException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid " + ex.step().slug() + " payload");
        pd.setType(URI.create("https://api.example.com/problems/validation"));
        pd.setProperty("errors", ex.violations().stream()
                .map(v -> Map.of("pointer", "/" + v.getPropertyPath().toString().replace('.', '/'),
                                 "message", v.getMessage()))
                .toList());
        return pd;
    }

    // Race between If-Match check and flush (or two concurrent requests with the same version)
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ProblemDetail optimisticLock(ObjectOptimisticLockingFailureException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.PRECONDITION_FAILED,
                "The application was modified concurrently; re-read and retry with the new ETag");
        pd.setType(URI.create("https://api.example.com/problems/concurrent-modification"));
        pd.setProperty("resourceId", String.valueOf(ex.getIdentifier()));
        return pd;
    }
}
```

**Design choices to state in the report.** These are inferences.
- **400 vs 422 for semantic validation.** Spring's own default is 400 (measured). Pick one and use it for both options so clients see one contract. If you choose 422, use `HttpStatus.UNPROCESSABLE_CONTENT`.
- **412 vs 409 for an optimistic-lock race.** If the client sent `If-Match`, 412 is the HTTP-native answer (RFC 9110). 409 suits "valid version, but the step is not allowed in this state".
- **Idempotency race.** Two concurrent requests with the same key both miss `findByKey`, and one loses on the unique constraint (`DataIntegrityViolationException`). Map that to 409 "request in progress" with `Retry-After`, or serialize with `SELECT … FOR UPDATE` on the application row.

### Gaps
- I could not confirm from Spring Data 2026.0 docs that Spring Data JPA translates Hibernate 7 `OptimisticLockException` specifically to `ObjectOptimisticLockingFailureException` and not only to the parent `OptimisticLockingFailureException`. Handle the parent `OptimisticLockingFailureException` to be safe.
- I did not test whether `handleExceptionInternal` in 7.0.11 still auto-populates `instance` when you pass your own `ProblemDetail`. Measured defaults did populate it.
- Boot 4.1.x's Framework line: the local BOM says 7.0.11, but current Spring docs describe 7.1 behaviour. Confirm with `mvn dependency:tree` in the real project.

---

## Q4. Camunda 8.10 adapter: `CamundaClient` publish vs correlate, `messageId`/TTL, business ID, Step-to-message mapping, outbox listener with Spring Modulith

### Takeaway
- **Publish vs correlate.** Use **publish** (`newPublishMessageCommand().messageName(..).correlationKey(..).messageId(eventId).timeToLive(..).variables(..)`) from an **after-commit outbox listener** (`@ApplicationModuleListener`). It is buffered by TTL and deduplicated by `messageId` while buffered, so it tolerates the process not yet waiting at the catch event and tolerates outbox retries. **Correlate** (`newCorrelateMessageCommand()…`) is synchronous and unbuffered. It suits only in-request calls where you need the `processInstanceKey` back and can fail the HTTP call.
- **Business ID.** Camunda 8.10 adds `businessId(String)` on both publish and correlate. It only affects message **start** events, where it enforces one active instance per business ID. It has no effect on the intermediate catch events used by wizard steps.

### Cited Findings
- **Publish vs correlate semantics.** "Publishing a message is a fire-and-forget action". The correlation endpoint "does not support message buffering" (it correlates immediately or not at all) and returns the key of a process instance it correlated with. A new instance from a message start event takes precedence over correlation with an existing instance. — [Official docs: Camunda 8 Messages](https://docs.camunda.io/docs/components/concepts/messages/)
- **TTL.** A message is buffered for its TTL and can be correlated during that time. TTL 0 means it is discarded if no subscription is open, and multiple buffered matches are consumed FIFO. — [Official docs: Camunda 8 Messages](https://docs.camunda.io/docs/components/concepts/messages/)
- **messageId uniqueness.** A message is rejected if a buffered message has the same name, correlation key and ID. After the buffered one is discarded, the same triple can be published again, so the scope is the buffer lifetime. Without an id there is no uniqueness check. — [Official docs: Camunda 8 Messages](https://docs.camunda.io/docs/components/concepts/messages/)
- **Business ID (8.10)** is an optional filter on top of name and correlation key.
  - Non-start events accept only name + correlationKey (+ businessId). "Business ID alone is not sufficient to correlate to a non-start subscription."
  - A message without a business ID still correlates to a subscription that has one.
  - A message with a business ID does not correlate to a subscription without one.
  - For start events, if an active instance already holds the business ID, the message stays buffered until the ID is released or the TTL expires.

  — [Official docs: Camunda 8 Messages](https://docs.camunda.io/docs/components/concepts/messages/)
- **Javadoc, camunda-client-java 8.10.0-alpha3, `PublishMessageCommandStep3`**:
  - `messageId(String)`: the message is rejected if another is published with the same id, name and correlation key.
  - `timeToLive(Duration)`
  - `businessId(String)`: "can enforce uniqueness for process instances created by message start events", with no effect on catch, boundary or intermediate events.
  - `variables(String|Object|InputStream|Map)`, `variable(String, Object)` and `tenantId(String)`.
  - From `FinalCommandStep`: `send()`, `execute()` and `requestTimeout(Duration)`.

  — [Vendor/Tool docs: javadoc.io PublishMessageCommandStep3 8.10.0-alpha3](https://javadoc.io/static/io.camunda/camunda-client-java/8.10.0-alpha3/io/camunda/client/api/command/PublishMessageCommandStep1.PublishMessageCommandStep3.html)
- **Javadoc 8.10.0-alpha3, `CorrelateMessageCommandStep3`**: `businessId(String)`, `variables(...)`, `variable(String, Object)`, `tenantId(...)`, and from `FinalCommandStep` `send()`/`execute()`/`requestTimeout(...)`. It extends `FinalCommandStep<CorrelateMessageResponse>`. — [Vendor/Tool docs: javadoc.io CorrelateMessageCommandStep3 8.10.0-alpha3](https://javadoc.io/static/io.camunda/camunda-client-java/8.10.0-alpha3/io/camunda/client/api/command/CorrelateMessageCommandStep1.CorrelateMessageCommandStep3.html)
- **Bytecode of camunda-client-java 8.8.3** (the latest version in local `~/.m2`):
  - `CorrelateMessageCommandStep1.messageName(String)` → Step2.
  - `Step2.correlationKey(String)` or `withoutCorrelationKey()` → Step3.
  - `FinalCommandStep<T>`: `CamundaFuture<T> send()`, `default T execute()` and `requestTimeout(Duration)`.
  - `CamundaFuture<T> extends Future<T>, CompletionStage<T>` and has `join()` and `join(long, TimeUnit)`.
  - `CorrelateMessageResponse`: `getMessageKey()`, `getTenantId()` and `getProcessInstanceKey()`.
  - `PublishMessageResponse`: `getMessageKey()` and `getTenantId()`.

  — [Local experiment: javap camunda-client-java 8.8.3]
- **Spring Boot starter (docs version 8.10).**
  - `camunda-spring-boot-starter` is "bundled with Spring Boot 4.1.x" and compatible with 4.2.x.
  - `camunda-spring-boot-4-starter` is identical.
  - `camunda-spring-boot-3-starter` is for Boot 3.5.x.
  - You inject the client with `@Autowired CamundaClient`.
  - Properties include `camunda.client.mode` (`self-managed`/`saas`), `camunda.client.grpc-address`, `camunda.client.rest-address`, `camunda.client.auth.*` and `camunda.client.cloud.*`.

  — [Official docs: Camunda Spring Boot Starter getting started (8.10)](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/)
- The Java client getting-started page (8.10) shows `CamundaClient.newClientBuilder().grpcAddress(URI).restAddress(URI).credentialsProvider(..).build()`. It does not show message commands. — [Official docs: Camunda Java client getting started](https://docs.camunda.io/docs/apis-tools/java-client/getting-started/)
- **Spring Modulith 2.2.**
  - `@ApplicationModuleListener` is a shortcut for `@Async @Transactional(propagation = REQUIRES_NEW) @TransactionalEventListener`.
  - Registry entries are written in the business transaction and marked completed when the listener succeeds; on failure they stay incomplete.
  - Re-publication on restart is opt-in via `spring.modulith.events.republish-outstanding-events-on-restart`.
  - `spring.modulith.events.completion-mode` takes `UPDATE` (default), `DELETE` or `ARCHIVE`.
  - Starters are `spring-modulith-starter-jpa` and `spring-modulith-starter-jdbc`.
  - `IncompleteEventPublications` resubmits by predicate or age, or via `resubmitIncompletePublications(ResubmissionOptions)` (since 2.0).

  — [Official docs: Spring Modulith Events](https://docs.spring.io/spring-modulith/reference/events.html)

### Inferences

#### C.1 Gateway / adapter (illustrative)

The API names are verified against 8.10.0-alpha3 Javadoc and 8.8.3 bytecode. `businessId` is 8.10 only.

```java
package com.example.loan.camunda;

import io.camunda.client.CamundaClient;
import io.camunda.client.api.response.CorrelateMessageResponse;
import io.camunda.client.api.response.PublishMessageResponse;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.Map;

/** ILLUSTRATIVE. The only class that knows Camunda. Correlation key = loan application id (string). */
@Component
public class LoanProcessGateway {
    private final CamundaClient client;
    private final Duration messageTtl;

    public LoanProcessGateway(CamundaClient client,
                              @org.springframework.beans.factory.annotation.Value("${loan.camunda.message-ttl:PT10M}") Duration messageTtl) {
        this.client = client; this.messageTtl = messageTtl;
    }

    /** Outbox path (async, retried): buffered + deduplicated while buffered. */
    public long publishStep(String messageName, String applicationId, String eventId, Map<String, Object> variables) {
        PublishMessageResponse r = client.newPublishMessageCommand()
                .messageName(messageName)
                .correlationKey(applicationId)
                .messageId(eventId)                 // dedup for outbox re-delivery within TTL
                .timeToLive(messageTtl)             // tolerate "process not yet at the catch event"
                .variables(variables)
                .send()
                .join(Duration.ofSeconds(10).toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        return r.getMessageKey();
    }

    /** Synchronous path (in-request): fails if nothing is waiting; returns the instance key. */
    public long correlateStepNow(String messageName, String applicationId, Map<String, Object> variables) {
        CorrelateMessageResponse r = client.newCorrelateMessageCommand()
                .messageName(messageName)
                .correlationKey(applicationId)
                .variables(variables)
                .send()
                .join();
        return r.getProcessInstanceKey();
    }

    /** Start of the loan process (8.10): businessId enforces one active instance per application. */
    public long startApplication(String applicationId, Map<String, Object> variables) {
        return client.newPublishMessageCommand()
                .messageName("loan.application.started")
                .correlationKey(applicationId)
                .businessId(applicationId)          // 8.10+: start-event uniqueness only
                .messageId("start-" + applicationId)
                .timeToLive(messageTtl)
                .variables(variables)
                .send().join().getMessageKey();
    }
}
```

The exception type thrown by `join()` when Camunda rejects a command, or when correlate finds no subscription, is **[unverified]**. I believe it is `io.camunda.client.api.command.ClientStatusException` for gRPC and `ProblemException` for REST, but I did not confirm either. The HTTP status of "no subscription found" on correlate is also unverified. Catch `io.camunda.client.api.command.ClientException`, or `RuntimeException`, at the adapter boundary and translate it.

#### C.2 Outbox relay with Spring Modulith (illustrative)

```java
package com.example.loan.camunda;

import com.example.loan.workflow.LoanStepCompleted;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * ILLUSTRATIVE. Runs AFTER the business TX commits (TransactionalEventListener default phase), async, in a new TX.
 * Success -> publication marked complete. Exception -> publication stays incomplete -> retried by
 * IncompleteEventPublications (scheduled) or on restart if republish-outstanding-events-on-restart=true.
 */
@Component
class LoanStepCamundaRelay {
    private final LoanProcessGateway gateway;
    LoanStepCamundaRelay(LoanProcessGateway gateway) { this.gateway = gateway; }

    @ApplicationModuleListener
    void on(LoanStepCompleted e) {
        gateway.publishStep(e.step().messageName(), e.applicationId().toString(), e.eventId().toString(), e.variables());
    }
}

@Component
class OutboxRetryJob {
    private final org.springframework.modulith.events.IncompleteEventPublications incomplete;
    OutboxRetryJob(org.springframework.modulith.events.IncompleteEventPublications incomplete) { this.incomplete = incomplete; }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "PT1M")
    void retry() { incomplete.resubmitIncompletePublicationsOlderThan(java.time.Duration.ofMinutes(2)); }  // [verify name]
}
```

```yaml
# application.yml (ILLUSTRATIVE)
camunda:
  client:
    mode: self-managed
    grpc-address: http://camunda:26500
    rest-address: http://camunda:8080
spring:
  modulith:
    events:
      republish-outstanding-events-on-restart: true
      completion-mode: archive          # keep an audit trail of delivered messages
loan:
  camunda:
    message-ttl: PT10M
```

`resubmitIncompletePublicationsOlderThan(Duration)` is my reading of the Modulith docs' "older than a given `Duration`" wording. The exact method name is **[unverified]**. The docs confirm only the `resubmitIncompletePublications(ResubmissionOptions)` form.

#### C.3 Step-to-message mapping and design notes
- **One message name per step** (`loan.income.submitted`, …) held in the `Step` enum. A late or duplicated message can then only correlate with the intended catch event. A generic `loan.step.submitted` + variable would let a retried INCOME message land on a later catch event that uses the same name.
- **Correlation key = application id** (string). With the 8.10 `businessId` on the start message, you get "one running loan process per application" without a custom pre-check.
- **`messageId` = outbox event id** (stable across retries), so duplicate publishes inside the TTL are rejected by the broker. Outside the TTL, rely on the BPMN shape: once the catch event is passed, a late duplicate just expires.
- **Ordering.** Modulith listeners are async. If a user submits INCOME then DOCUMENTS quickly, the two publishes may race, but TTL buffering + per-step names + the BPMN sequence make that safe. A correlate-based design would fail the second call if the process had not yet reached the DOCUMENTS catch event.
- **Variables.** Send only what gateways and decisions need (amounts, flags, ids), not the full PII payload. The system of record stays your DB.
- **`@Async` caveat [unverified].** `@ApplicationModuleListener` includes `@Async`. Whether Spring Modulith/Boot auto-enables async processing, or you need `@EnableAsync`, was not confirmed this session. Check the Modulith "Event Publication Registry" and Boot task-execution docs.

### Gaps
- Camunda 8.10 GA Javadoc: javadoc.io's "latest" resolved to **8.10.0-alpha3**, and I could not view a GA 8.10.x Javadoc. Method names match the 8.8.3 bytecode plus the new `businessId`.
- I did not verify the exception types and REST status codes returned by correlate when no subscription matches.
- I did not verify the Spring Modulith `IncompleteEventPublications` convenience-method names or async auto-enablement.

---

## Q5. Testing each option: `@WebMvcTest` for binding/validation and Camunda Process Test for the BPMN

### Takeaway
- **Web layer.** Use `@WebMvcTest(Controller.class)` with MockMvc and a mocked `LoanWorkflowService`. Assert status, `Content-Type: application/problem+json`, `type` and `errors[]`, covering every binding branch in the tables above.
- **Process layer.** Use `@SpringBootTest @CamundaSpringProcessTest`, inject `CamundaClient` and `CamundaProcessTestContext`, and assert with `CamundaAssert.assertThat(processInstance)` (`isActive()`, `hasCompletedElements(..)`, `hasActiveElements(..)`, `isCompleted()`). In Boot 4, `@WebMvcTest` lives in `org.springframework.boot.webmvc.test.autoconfigure` and needs the `spring-boot-webmvc-test` test dependency.

### Cited Findings
- Boot 4.1.3: `@WebMvcTest` imported from `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest` compiled and ran with the test dependencies `spring-boot-starter-test` + `spring-boot-webmvc-test`. — [Local experiment E1–E4 pom]
- Camunda Process Test with Spring:
  - The artifact is `camunda-process-test-spring` (test scope). Boot 3 uses `camunda-process-test-spring-boot-3`.
  - `@CamundaSpringProcessTest` is placed with `@SpringBootTest` and "registers the Camunda test execution listener that starts and stops the test runtime".
  - The runtime defaults to Testcontainers; a remote runtime is also possible.
  - The example asserts `CamundaAssert.assertThat(processInstance).isActive()`.

  — [Official docs: Camunda Process Test getting started](https://docs.camunda.io/docs/apis-tools/testing/getting-started/)
- From the 8.8.3 bytecode:
  - `ProcessInstanceAssert` has `isActive()`, `isCompleted()`, `isTerminated()`, `isCreated()`, `hasActiveElements(String...)`, `hasCompletedElements(String...)`, `hasCompletedElementsInOrder(...)`, `hasNoActiveElements(...)`, `hasActiveElementsExactly(...)`, `hasVariable(String, Object)` and `hasVariableNames(...)`.
  - `CamundaProcessTestContext` has `createClient()`, `increaseTime(Duration)`, `setTime(Instant)`, `mockJobWorker(String)`, `completeJob(..)`, `completeUserTask(..)`, `mockChildProcess(..)` and `mockDmnDecision(..)`.
  - `io.camunda.process.test.api.CamundaSpringProcessTest` is in `camunda-process-test-spring-8.8.3.jar`.

  — [Local experiment: javap camunda-process-test-java/-spring 8.8.3]

### Inferences

#### T.1 Option A web test (illustrative)

```java
@WebMvcTest(LoanStepController.class)
@Import({WebConfig.class, ApiExceptionHandler.class, StepHandlerRegistry.class /* + handler beans or a test config */})
class LoanStepControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean LoanWorkflowService workflow;   // org.springframework.test.context.bean.override.mockito.MockitoBean

    @Test void kebabSlugBindsToEnum() throws Exception {
        given(workflow.apply(any())).willReturn(new StepResult(ID, ApplicationStatus.INCOME_DONE, 4, Set.of("SUBMIT_DOCUMENTS")));
        mvc.perform(put("/loan-applications/{id}/steps/income", ID)
                    .header("If-Match", "\"3\"").header("Idempotency-Key", "k1")
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {"monthlyIncome":50000,"employerName":"ACME","employmentType":"SALARIED"}"""))
           .andExpect(status().isOk())
           .andExpect(header().string("ETag", "\"4\""));
    }

    @Test void unknownStepIs404Problem() throws Exception {
        mvc.perform(put("/loan-applications/{id}/steps/salary", ID).header("If-Match", "\"3\"")
                    .contentType(APPLICATION_JSON).content("{}"))
           .andExpect(status().isNotFound())
           .andExpect(content().contentType("application/problem+json"))
           .andExpect(jsonPath("$.allowedSteps").isArray());
    }

    @Test void invalidPayloadListsErrors() throws Exception {
        mvc.perform(put("/loan-applications/{id}/steps/income", ID).header("If-Match", "\"3\"")
                    .contentType(APPLICATION_JSON).content("{\"monthlyIncome\":-1}"))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors[?(@.pointer=='/monthlyIncome')]").exists());
    }

    @Test void missingIfMatchIs428() throws Exception {
        mvc.perform(put("/loan-applications/{id}/steps/income", ID).contentType(APPLICATION_JSON).content(VALID_INCOME))
           .andExpect(status().isPreconditionRequired());
    }
}
```

#### T.2 Option B web test (illustrative)

```java
@WebMvcTest(LoanActionController.class)
@Import(ApiExceptionHandler.class)
class LoanActionControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean LoanWorkflowService workflow;

    @ParameterizedTest
    @ValueSource(strings = {"{\"action\":\"FLY\",\"data\":{}}", "{\"data\":{}}", "{\"action\":\"submit_income\",\"data\":{}}"})
    void unknownOrMissingActionIsProblem(String body) throws Exception {
        mvc.perform(post("/loan-applications/{id}/actions", ID).header("If-Match", "\"1\"").header("Idempotency-Key", "k")
                    .contentType(APPLICATION_JSON).content(body))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.type").value("https://api.example.com/problems/unknown-action"))
           .andExpect(jsonPath("$.allowedActions").isArray());
    }

    @Test void nestedValidationCascadesIntoData() throws Exception {
        mvc.perform(post("/loan-applications/{id}/actions", ID).header("If-Match", "\"1\"").header("Idempotency-Key", "k")
                    .contentType(APPLICATION_JSON)
                    .content("{\"action\":\"SUBMIT_INCOME\",\"data\":{\"monthlyIncome\":-5,\"employerName\":\"x\",\"employmentType\":\"SALARIED\"}}"))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors[?(@.pointer=='/data/monthlyIncome')]").exists());   // field path "data.monthlyIncome" (E4)
    }
}
```

#### T.3 Process test (illustrative; annotation and assert names verified against 8.8.3 bytecode and the 8.10 docs page)

```java
@SpringBootTest
@CamundaSpringProcessTest
class LoanProcessTest {
    @Autowired CamundaClient client;
    @Autowired CamundaProcessTestContext ctx;
    @Autowired LoanProcessGateway gateway;      // real adapter against the test runtime

    @Test void incomeMessageAdvancesTheProcess() {
        String appId = UUID.randomUUID().toString();
        gateway.startApplication(appId, Map.of("applicationId", appId));
        ProcessInstanceEvent pi = /* or look up via client search API */ null;   // [simplify: start via newCreateInstanceCommand in test]

        gateway.publishStep("loan.personal-info.submitted", appId, UUID.randomUUID().toString(), Map.of());
        gateway.publishStep("loan.income.submitted",        appId, UUID.randomUUID().toString(), Map.of("monthlyIncome", 50000));

        CamundaAssert.assertThat(pi)
                .hasCompletedElements("Catch_PersonalInfo", "Catch_Income")
                .hasActiveElements("Catch_Documents");
    }

    @Test void duplicateMessageIdIsRejectedWhileBuffered() {
        // publish twice with same messageId before the process reaches the catch event -> second publish rejected
    }
}
```

Testing pitfalls (inference):
- **Outbox tests.** `@ApplicationModuleListener` is async and after-commit, so a `@Transactional` test method that rolls back will **never** fire the relay. Use Spring Modulith's `Scenario` API, or commit explicitly, in integration tests. I did not research the `Scenario` API this session.
- **Process tests** start containers (Testcontainers by default), so keep them in a separate Maven profile or failsafe phase.

### Gaps
- I did not verify a by-correlation-key/business-ID lookup in the Camunda search API that would fetch the `ProcessInstanceEvent` created via a message start in tests. The T.3 sketch leaves it as a placeholder.
- I did not research the Spring Modulith `Scenario` testing API or the `@ApplicationModuleTest` details.
- I did not verify that `MockMvcTester` (AssertJ style), an alternative to MockMvc, is the Boot 4.1 default recommendation.
