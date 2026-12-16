# Contract (OpenAPI 3.1) and request validation for generic "workflow step" endpoints: Option A (step in path) vs Option B (action in body)

Context: a loan-application wizard API in front of a Camunda 8 process. Steps are PERSONAL_INFO, INCOME, DOCUMENTS, then CONFIRM, plus CANCEL. Spring Boot 4.1, Java 21. Both options return the same `LoanApplication` representation with `ETag`, require `If-Match` on writes, and return RFC 9457 `application/problem+json` errors.

Labels: **[Official/Spec]**, **[Vendor/Tool docs]**, **[Community/opinion]**. Every YAML, HTTP or Java snippet in this file was **written for these notes as an illustration (ILLUSTRATIVE)**. None is copied from a source.

Sources this session: the OAS 3.1.1 spec, the JSON Schema docs, Zalando guidelines, openapi-generator docs and releases, springdoc docs and issues, the oasdiff checker package, and the networknt README were fetched. RFC 9110, 9457 and 6585 section wording is cited from the RFC Editor URLs but was **not re-fetched this session** (see Gaps).

---

## Q1. OpenAPI 3.1.1 for Option A (`PUT /loan-applications/{id}/steps/{step}`): enum path parameter + per-step body. Can the spec tie the path value to the body schema?

### Takeaway
OpenAPI 3.1.1 **cannot** link a path-parameter value to a request-body schema. The Discriminator Object only reads a property **in the payload**, and it may not change the validation result.

There are three ways to describe A:
- **(ii)** Declare **one concrete path item per step** (`/steps/personal-info`, `/steps/income`, `/steps/documents`). This is legal and the most precise. The server can still route all three through one handler.
- **(i)** Keep the templated `{step}` with a `oneOf` body and add a redundant `stepType` property plus `discriminator.mapping`. The server then has to check that the path and the body agree.
- **(iii)** Keep the templated `{step}` and use JSON Schema 2020-12 `if/then` keyed on a body property. This has the same coupling limitation as (i) and is weaker for code generation.

Recommendation for A: use **(ii)**.

### Cited Findings
**Paths and templating**
- [Official/Spec] "When matching URLs, concrete (non-templated) paths would be matched before their templated counterparts." — [OAS 3.1.1 §4.8.8.1 Paths Object](https://spec.openapis.org/oas/v3.1.1.html#paths-object)
- [Official/Spec] "Templated paths with the same hierarchy but different templated names MUST NOT exist as they are identical." The spec's example of an identical, invalid pair is `/pets/{petId}` and `/pets/{name}`. — [OAS 3.1.1 §4.8.8.1–4.8.8.2](https://spec.openapis.org/oas/v3.1.1.html#path-templating-matching)
- [Official/Spec] "In case of ambiguous matching, it's up to the tooling to decide which one to use." The spec gives `/{entity}/me` and `/books/{id}` as a possibly ambiguous pair. It gives `/pets/{petId}` and `/pets/mine` as a valid pair where the concrete path wins. — [OAS 3.1.1 §4.8.8.2](https://spec.openapis.org/oas/v3.1.1.html#path-templating-matching)
- [Official/Spec] Each template expression MUST correspond to a path parameter. Path parameter values "MUST NOT contain any unescaped 'generic syntax' characters" such as `/`, `?` and `#`. — [OAS 3.1.1 §3.5 Path Templating](https://spec.openapis.org/oas/v3.1.1.html#path-templating)
- [Official/Spec] For `in: path`, `required` "is REQUIRED and its value MUST be true." — [OAS 3.1.1 §4.8.12 Parameter Object](https://spec.openapis.org/oas/v3.1.1.html#parameter-object)

**Discriminator Object**
- [Official/Spec] `propertyName` is "The name of the property **in the payload** that will hold the discriminating value." The spec has no mechanism to discriminate on a path or header value. — [OAS 3.1.1 §4.8.25.1](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)
- [Official/Spec] "`discriminator` MUST NOT change the validation outcome of the schema." A discriminator "MAY be used as a 'hint' to improve the efficiency of selection of the matching schema" and "cannot change the validation result of the `oneOf`". — [OAS 3.1.1 §4.8.25, §4.8.25.4](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)
- [Official/Spec] A discriminator is legal only with `oneOf`, `anyOf` or `allOf`. With `oneOf` or `anyOf`, "all possible schemas MUST be listed explicitly". Other combinations are undefined. — [OAS 3.1.1 §4.8.25.2](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)

**JSON Schema 2020-12 keywords**
- [Official/Spec] `if`/`then`/`else` and `unevaluatedProperties` are applicator keywords in JSON Schema 2020-12 core. OAS 3.1 uses that dialect, so both can be used in 3.1 schemas. — [JSON Schema 2020-12 Core](https://json-schema.org/draft/2020-12/json-schema-core); `const` and `enum` are in [JSON Schema 2020-12 Validation](https://json-schema.org/draft/2020-12/json-schema-validation)

### Inferences
- **Option (ii), concrete path items:**
  - It is spec-legal because each concrete path is a different path item.
  - It avoids the "identical templated paths" rule because no two templated paths share a hierarchy.
  - If you also keep a templated `/steps/{step}` next to the concrete ones, concrete paths are matched first per §4.8.8.1. That is legal but redundant. Drop the templated one.
  - Code generators then emit three typed operations (`putPersonalInfoStep(PersonalInfoStep)`, …), so typing is exact.
  - On the server, Spring can map all three to one `@PutMapping("/loan-applications/{id}/steps/{step}")` method or to three methods. The contract does not dictate the routing.
- **Option (i), templated `{step}` plus `oneOf` and `stepType`:** the contract becomes self-consistent only if the server enforces `path.step == body.stepType`. That rule is invisible to the spec, so it has to be written in `description` and enforced in code (example: the `step-mismatch` problem in Q3).
- **Option (iii), `if/then`:** it can only key on a body property, so it does not solve the path-coupling problem either. It adds nothing over (i) except more targeted validator error messages, and code generators generally do not model `if/then` (see Q4).

### Illustrative examples: OpenAPI 3.1 YAML for Option A (ILLUSTRATIVE)

**Shared components.** Both A and B use these.

```yaml
# ILLUSTRATIVE - shared components (used by A and B)
openapi: 3.1.1
info: { title: Loan Application API, version: 1.0.0 }
components:
  parameters:
    ApplicationId:
      name: id
      in: path
      required: true            # MUST be true for path params (OAS 3.1.1 §4.8.12)
      schema: { type: string, format: uuid }
    IfMatch:
      name: If-Match
      in: header
      required: true            # missing -> 428 (RFC 6585 §3)
      description: Strong ETag from the last GET/PUT/POST response. Stale -> 412.
      schema: { type: string, examples: ['"7"'] }
  headers:
    ETag:
      description: Strong entity tag of the LoanApplication (version number).
      schema: { type: string, examples: ['"8"'] }
  schemas:
    StepName:
      type: string
      enum: [PERSONAL_INFO, INCOME, DOCUMENTS, CONFIRM]
    ActionName:
      type: string
      enum: [SUBMIT_PERSONAL_INFO, SUBMIT_INCOME, SUBMIT_DOCUMENTS, CONFIRM, CANCEL]
    LoanApplication:
      type: object
      required: [id, status, currentStep, steps, allowedActions]
      properties:
        id: { type: string, format: uuid }
        status: { type: string, enum: [IN_PROGRESS, SUBMITTED, CANCELLED, APPROVED, REJECTED] }
        currentStep: { oneOf: [ { $ref: '#/components/schemas/StepName' }, { type: 'null' } ] }
        steps:
          type: array
          items:
            type: object
            required: [step, state]
            properties:
              step: { $ref: '#/components/schemas/StepName' }
              state: { type: string, enum: [PENDING, COMPLETED] }
              completedAt: { type: string, format: date-time }
        allowedActions:
          type: array
          items: { $ref: '#/components/schemas/ActionName' }
    # --- step payloads (same data schemas reused by Option B's `data`) ---
    PersonalInfo:
      type: object
      required: [firstName, lastName, dateOfBirth, nationalIdLast4]
      properties:
        firstName: { type: string, minLength: 1, maxLength: 100 }
        lastName: { type: string, minLength: 1, maxLength: 100 }
        dateOfBirth: { type: string, format: date }
        nationalIdLast4: { type: string, pattern: '^[0-9]{4}$' }
      unevaluatedProperties: false
    Income:
      type: object
      required: [employmentType, monthlyIncome, currency]
      properties:
        employmentType: { type: string, enum: [SALARIED, SELF_EMPLOYED, UNEMPLOYED] }
        monthlyIncome: { type: number, exclusiveMinimum: 0 }
        currency: { type: string, pattern: '^[A-Z]{3}$' }
        employerName: { type: string, maxLength: 200 }
      unevaluatedProperties: false
    Documents:
      type: object
      required: [documentIds]
      properties:
        documentIds:
          type: array
          minItems: 1
          items: { type: string, format: uuid }
      unevaluatedProperties: false
    Problem:                         # RFC 9457 §3.1 members + extensions (§3.2)
      type: object
      properties:
        type: { type: string, format: uri-reference }
        title: { type: string }
        status: { type: integer }
        detail: { type: string }
        instance: { type: string, format: uri-reference }
    ValidationProblem:
      allOf:
        - $ref: '#/components/schemas/Problem'
        - type: object
          properties:
            errors:
              type: array
              items:
                type: object
                required: [pointer, detail]
                properties:
                  pointer: { type: string, description: JSON Pointer (RFC 6901) into the request body }
                  detail: { type: string }
    StateConflictProblem:
      allOf:
        - $ref: '#/components/schemas/Problem'
        - type: object
          properties:
            currentStep: { $ref: '#/components/schemas/StepName' }
            allowedActions: { type: array, items: { $ref: '#/components/schemas/ActionName' } }
  responses:
    ApplicationOk:
      description: Updated application
      headers: { ETag: { $ref: '#/components/headers/ETag' } }
      content: { application/json: { schema: { $ref: '#/components/schemas/LoanApplication' } } }
    BadRequest:
      description: Malformed body or schema violation
      content: { application/problem+json: { schema: { $ref: '#/components/schemas/ValidationProblem' } } }
    NotFound:
      description: Application (or step sub-resource) not found
      content: { application/problem+json: { schema: { $ref: '#/components/schemas/Problem' } } }
    Conflict:
      description: Step/action not allowed in current state
      content: { application/problem+json: { schema: { $ref: '#/components/schemas/StateConflictProblem' } } }
    PreconditionFailed:
      description: If-Match does not match current ETag
      content: { application/problem+json: { schema: { $ref: '#/components/schemas/Problem' } } }
    PreconditionRequired:
      description: If-Match header missing
      content: { application/problem+json: { schema: { $ref: '#/components/schemas/Problem' } } }
    UnprocessableContent:
      description: Well-formed but semantically invalid (business rule) content
      content: { application/problem+json: { schema: { $ref: '#/components/schemas/ValidationProblem' } } }
```

**A-(ii), recommended: one concrete path item per step.**

```yaml
# ILLUSTRATIVE - Option A-(ii): concrete path items (legal per OAS 3.1.1 §4.8.8)
paths:
  /loan-applications/{id}/steps/personal-info:
    parameters:
      - $ref: '#/components/parameters/ApplicationId'
      - $ref: '#/components/parameters/IfMatch'
    put:
      operationId: putPersonalInfoStep
      tags: [steps]
      requestBody:
        required: true
        content:
          application/json:
            schema: { $ref: '#/components/schemas/PersonalInfo' }
      responses: &stepResponses
        '200': { $ref: '#/components/responses/ApplicationOk' }
        '400': { $ref: '#/components/responses/BadRequest' }
        '404': { $ref: '#/components/responses/NotFound' }
        '409': { $ref: '#/components/responses/Conflict' }
        '412': { $ref: '#/components/responses/PreconditionFailed' }
        '422': { $ref: '#/components/responses/UnprocessableContent' }
        '428': { $ref: '#/components/responses/PreconditionRequired' }
  /loan-applications/{id}/steps/income:
    parameters:
      - $ref: '#/components/parameters/ApplicationId'
      - $ref: '#/components/parameters/IfMatch'
    put:
      operationId: putIncomeStep
      tags: [steps]
      requestBody:
        required: true
        content: { application/json: { schema: { $ref: '#/components/schemas/Income' } } }
      responses: *stepResponses     # YAML anchors are resolved by most parsers; inline them if your tooling objects
  /loan-applications/{id}/steps/documents:
    parameters:
      - $ref: '#/components/parameters/ApplicationId'
      - $ref: '#/components/parameters/IfMatch'
    put:
      operationId: putDocumentsStep
      tags: [steps]
      requestBody:
        required: true
        content: { application/json: { schema: { $ref: '#/components/schemas/Documents' } } }
      responses: *stepResponses
  # CONFIRM / CANCEL in Option A are typically separate sub-resources or actions, e.g.
  # POST /loan-applications/{id}/confirmation  and  POST /loan-applications/{id}/cancellation
```

**A-(i): templated `{step}` + `oneOf` + redundant `stepType` + discriminator.**

```yaml
# ILLUSTRATIVE - Option A-(i): templated {step} + oneOf + redundant stepType + discriminator
paths:
  /loan-applications/{id}/steps/{step}:
    parameters:
      - $ref: '#/components/parameters/ApplicationId'
      - name: step
        in: path
        required: true
        schema: { type: string, enum: [personal-info, income, documents] }
      - $ref: '#/components/parameters/IfMatch'
    put:
      operationId: putStep
      description: >
        body.stepType MUST equal the {step} path segment. This coupling is NOT expressible in
        OpenAPI (discriminator reads only payload properties, OAS 3.1.1 §4.8.25.1); the server
        rejects mismatches with problem type .../step-mismatch (400).
      requestBody:
        required: true
        content:
          application/json:
            schema:
              oneOf:
                - $ref: '#/components/schemas/PersonalInfoStepBody'
                - $ref: '#/components/schemas/IncomeStepBody'
                - $ref: '#/components/schemas/DocumentsStepBody'
              discriminator:
                propertyName: stepType
                mapping:
                  personal-info: '#/components/schemas/PersonalInfoStepBody'
                  income: '#/components/schemas/IncomeStepBody'
                  documents: '#/components/schemas/DocumentsStepBody'
      responses: { '200': { $ref: '#/components/responses/ApplicationOk' } }  # + same error set as above
components:
  schemas:
    IncomeStepBody:
      type: object
      required: [stepType]                       # discriminator property must be required
      properties:
        stepType: { type: string, const: income }  # makes oneOf branches mutually exclusive
      allOf: [ { $ref: '#/components/schemas/Income' } ]
      unevaluatedProperties: false
    # PersonalInfoStepBody / DocumentsStepBody analogous (const: personal-info / documents)
```

Important caveat for A-(i): `Income` already has `unevaluatedProperties: false`. A subschema's `unevaluatedProperties` cannot "see" sibling properties declared outside it, so `stepType` would be rejected. When composing, either put `unevaluatedProperties: false` **only at the outermost level**, or define a separate non-strict base schema. — [JSON Schema docs: unevaluatedProperties](https://json-schema.org/understanding-json-schema/reference/object#unevaluatedproperties) [Official/Spec]

**A-(iii): `if/then` keyed on a body property.** This still cannot see `{step}`.

```yaml
# ILLUSTRATIVE - Option A-(iii)
StepBody:
  type: object
  required: [stepType]
  properties:
    stepType: { type: string, enum: [personal-info, income, documents] }
  allOf:
    - if:   { properties: { stepType: { const: income } } }
      then: { $ref: '#/components/schemas/IncomeFields' }       # non-strict field schema
    - if:   { properties: { stepType: { const: documents } } }
      then: { $ref: '#/components/schemas/DocumentsFields' }
  unevaluatedProperties: false    # outermost only
```

### Gaps
- No OpenAPI 3.1.x or 3.2 mechanism ties path parameter values to request-body schemas. I found no proposal for one, and OAS 3.2 was not checked in this session.
- I did not verify how specific code generators handle a templated path and concrete paths that share a prefix. The spec explicitly leaves ambiguous matching to tooling.

---

## Q2. OpenAPI 3.1.1 for Option B (`POST /loan-applications/{id}/actions`): `oneOf` + `discriminator(propertyName: action)` + `mapping`; envelope vs flat; strict variants

### Takeaway
Option B is the case the Discriminator Object was designed for, because the discriminating value is a payload property. Build it this way:
- List every variant explicitly in `oneOf`.
- Give each variant `action: {const: ...}` and put `action` in `required`.
- Add an explicit `mapping` from action values (UPPER_SNAKE) to component schemas.
- Use `unevaluatedProperties: false` on each variant for strictness.

An **envelope** `{action, data}` lets `data` reuse the same `PersonalInfo` / `Income` / `Documents` schemas as Option A. It also keeps the discriminator out of business fields.

### Cited Findings
- [Official/Spec] The `propertyName` property "SHOULD be required in the payload schema, as the behavior when the property is absent is undefined" (§4.8.25.1). §4.8.24.4.1 states it more strongly: "the `discriminator` field MUST be a required field." The spec is internally inconsistent here (SHOULD vs MUST). — [OAS 3.1.1 §4.8.25.1 / §4.8.24.4.1](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)
- [Official/Spec] Default lookup: without a `mapping` entry, the property value "is used as the name of the associated schema under the" Components Object. `mapping` maps a value to a component name or a URI. For ambiguous values a schema name is RECOMMENDED, and authors MUST prefix with `./` to force URI interpretation. — [OAS 3.1.1 §4.8.25.3](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)
- [Official/Spec] If no schema matches, "validation SHOULD fail." The discriminator cannot change the `oneOf` result. — [OAS 3.1.1 §4.8.25.4](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)
- [Official/Spec] The `allOf`-parent discriminator form "is only useful for non-validation use cases". Validating against the parent "does not perform a search for child schemas". — [OAS 3.1.1 §4.8.25.2](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)
- [Official/Spec] `additionalProperties` "only recognizes properties declared in the same subschema as itself". `unevaluatedProperties` collects properties successfully evaluated across subschemas (`allOf`, `if/then`, `$ref`). — [JSON Schema: unevaluatedProperties](https://json-schema.org/understanding-json-schema/reference/object#unevaluatedproperties)
- [Community/opinion] Zalando: "MUST keep URLs verb-free … the only place where actions should appear is in the HTTP methods" (#141), and "MUST avoid actions — think about resources" (#138). An `/actions` collection of command resources is a common resource-ification of commands, but it sits in tension with this rule. — [Zalando #141](https://opensource.zalando.com/restful-api-guidelines/#141), [Zalando #138](https://opensource.zalando.com/restful-api-guidelines/#138)
- [Community/opinion] Zalando #240: enum values SHOULD be UPPER_SNAKE_CASE strings. This fits `SUBMIT_INCOME`. — [Zalando #240](https://opensource.zalando.com/restful-api-guidelines/#240)
- [Community/opinion] A tapir PR note says that children of a `oneOf` with a discriminator should declare the discriminator as a property because other tooling depends on it. — [softwaremill/tapir PR #3958](https://github.com/softwaremill/tapir/pull/3958)

### Inferences
- **Why `action` must be `required` and `const`-constrained in each branch:**
  - Without `const`, two branches with optional `data` (for example CONFIRM and CANCEL) could both match, and `oneOf` fails on more than one match.
  - Without `required`, a body with no `action` might still match a permissive branch, or behaviour is undefined per spec.
  - On the Java side, Jackson needs the type id to choose the subtype (see Q4/Q3 for how a missing id surfaces).
- **Envelope vs flat:**
  - Envelope `{action, data}`:
    - It lets `data` reuse Option A's schemas unchanged.
    - It keeps a clean place for command metadata (`action`, maybe `clientRequestId`).
    - `data` can be omitted for CONFIRM and CANCEL when there is no payload.
  - Flat `{action, firstName, …}`:
    - It is one level shallower and maps directly to Jackson `@JsonTypeInfo(include = PROPERTY)`.
    - It mixes command and business fields, and it risks name clashes (a field named `action` in a future step).
  - Both are valid OAS. Envelope is the cleaner choice when the same step schemas are shared with A or with runtime JSON Schemas (Q5).
- **Prefer `oneOf` over the `allOf`-parent discriminator pattern** when you want validation. Per §4.8.25.2, the `allOf` form does not validate children.
- **`if/then/else` alternative:** it gives per-action targeted error messages because a validator reports only the `then` branch's failures. `oneOf` failures tend to report errors from every branch. Generators ignore `if/then`, so keep `oneOf` + `discriminator` as the primary contract.

### Illustrative examples: OpenAPI 3.1 YAML for Option B (ILLUSTRATIVE)

**Envelope style (recommended).**

```yaml
# ILLUSTRATIVE - Option B: command endpoint, envelope style
paths:
  /loan-applications/{id}/actions:
    parameters:
      - $ref: '#/components/parameters/ApplicationId'
      - $ref: '#/components/parameters/IfMatch'
    post:
      operationId: performAction
      requestBody:
        required: true
        content:
          application/json:
            schema: { $ref: '#/components/schemas/ApplicationAction' }
            examples:
              submitIncome:
                value: { action: SUBMIT_INCOME, data: { employmentType: SALARIED, monthlyIncome: 85000, currency: THB } }
              cancel:
                value: { action: CANCEL, data: { reason: CUSTOMER_REQUEST } }
      responses:
        '200': { $ref: '#/components/responses/ApplicationOk' }
        '400': { $ref: '#/components/responses/BadRequest' }      # unknown action, schema violation
        '404': { $ref: '#/components/responses/NotFound' }        # application id not found
        '409': { $ref: '#/components/responses/Conflict' }        # action not in allowedActions
        '412': { $ref: '#/components/responses/PreconditionFailed' }
        '422': { $ref: '#/components/responses/UnprocessableContent' }
        '428': { $ref: '#/components/responses/PreconditionRequired' }
components:
  schemas:
    ApplicationAction:
      oneOf:
        - $ref: '#/components/schemas/SubmitPersonalInfoAction'
        - $ref: '#/components/schemas/SubmitIncomeAction'
        - $ref: '#/components/schemas/SubmitDocumentsAction'
        - $ref: '#/components/schemas/ConfirmAction'
        - $ref: '#/components/schemas/CancelAction'
      discriminator:
        propertyName: action
        mapping:
          SUBMIT_PERSONAL_INFO: '#/components/schemas/SubmitPersonalInfoAction'
          SUBMIT_INCOME:        '#/components/schemas/SubmitIncomeAction'
          SUBMIT_DOCUMENTS:     '#/components/schemas/SubmitDocumentsAction'
          CONFIRM:              '#/components/schemas/ConfirmAction'
          CANCEL:               '#/components/schemas/CancelAction'
    SubmitPersonalInfoAction:
      type: object
      required: [action, data]
      properties:
        action: { type: string, const: SUBMIT_PERSONAL_INFO }
        data: { $ref: '#/components/schemas/PersonalInfo' }
      unevaluatedProperties: false
    SubmitIncomeAction:
      type: object
      required: [action, data]
      properties:
        action: { type: string, const: SUBMIT_INCOME }
        data: { $ref: '#/components/schemas/Income' }
      unevaluatedProperties: false
    SubmitDocumentsAction:
      type: object
      required: [action, data]
      properties:
        action: { type: string, const: SUBMIT_DOCUMENTS }
        data: { $ref: '#/components/schemas/Documents' }
      unevaluatedProperties: false
    ConfirmAction:
      type: object
      required: [action, data]
      properties:
        action: { type: string, const: CONFIRM }
        data:
          type: object
          required: [acceptedTermsVersion]
          properties:
            acceptedTermsVersion: { type: string }
          unevaluatedProperties: false
      unevaluatedProperties: false
    CancelAction:
      type: object
      required: [action]
      properties:
        action: { type: string, const: CANCEL }
        data:
          type: object
          properties:
            reason: { type: string, enum: [CUSTOMER_REQUEST, DUPLICATE, OTHER] }
            comment: { type: string, maxLength: 500 }
          unevaluatedProperties: false
      unevaluatedProperties: false
```

Generator compatibility note: some generators handle `const` poorly. A common fallback is `enum: [SUBMIT_INCOME]`, a single-value enum. This is an inference; verify per generator.

**Flat-style variant.**

```yaml
# ILLUSTRATIVE - Option B flat style (one variant shown)
SubmitIncomeActionFlat:
  type: object
  required: [action, employmentType, monthlyIncome, currency]
  properties:
    action: { type: string, const: SUBMIT_INCOME }
  allOf: [ { $ref: '#/components/schemas/IncomeFields' } ]   # IncomeFields = Income without unevaluatedProperties
  unevaluatedProperties: false                               # outermost only
```

**Strict `if/then` formulation** (alternative or companion for runtime validation; codegen ignores it).

```yaml
# ILLUSTRATIVE - if/then formulation of B
ApplicationActionConditional:
  type: object
  required: [action]
  properties:
    action: { type: string, enum: [SUBMIT_PERSONAL_INFO, SUBMIT_INCOME, SUBMIT_DOCUMENTS, CONFIRM, CANCEL] }
    data: true
  allOf:
    - if:   { properties: { action: { const: SUBMIT_INCOME } } }
      then: { required: [data], properties: { data: { $ref: '#/components/schemas/Income' } } }
    - if:   { properties: { action: { const: SUBMIT_DOCUMENTS } } }
      then: { required: [data], properties: { data: { $ref: '#/components/schemas/Documents' } } }
    # ... one if/then per action
  unevaluatedProperties: false
```

**Spring Boot 4 / Java 21 server binding for B.**

```java
// ILLUSTRATIVE - Spring Boot 4 / Java 21 server binding for Option B (envelope)
// Jackson 3 keeps annotations in com.fasterxml.jackson.annotation (verify for your version).
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY,
              property = "action", visible = true)
@JsonSubTypes({
  @JsonSubTypes.Type(value = SubmitPersonalInfo.class, name = "SUBMIT_PERSONAL_INFO"),
  @JsonSubTypes.Type(value = SubmitIncome.class,       name = "SUBMIT_INCOME"),
  @JsonSubTypes.Type(value = SubmitDocuments.class,    name = "SUBMIT_DOCUMENTS"),
  @JsonSubTypes.Type(value = Confirm.class,            name = "CONFIRM"),
  @JsonSubTypes.Type(value = Cancel.class,             name = "CANCEL")})
public sealed interface ApplicationAction
    permits SubmitPersonalInfo, SubmitIncome, SubmitDocuments, Confirm, Cancel {
  ActionName action();
}
public record SubmitIncome(ActionName action, @Valid @NotNull IncomeData data) implements ApplicationAction {}
public record Cancel(ActionName action, @Valid CancelData data) implements ApplicationAction {}
// ...

@PostMapping(path = "/loan-applications/{id}/actions", consumes = "application/json")
ResponseEntity<LoanApplicationDto> act(@PathVariable UUID id,
                                       @RequestHeader(name = "If-Match", required = false) String ifMatch,
                                       @Valid @RequestBody ApplicationAction cmd) {
  if (ifMatch == null) throw new PreconditionRequiredException();          // -> 428
  var app = service.load(id);                                              // -> 404 if absent
  if (!app.etag().equals(ifMatch)) throw new PreconditionFailedException(); // -> 412
  if (!app.allowedActions().contains(cmd.action()))
      throw new StateConflictException(app);                               // -> 409
  var updated = switch (cmd) {                     // exhaustive over sealed type (Java 21)
    case SubmitPersonalInfo c -> service.submitPersonalInfo(app, c.data());
    case SubmitIncome c       -> service.submitIncome(app, c.data());
    case SubmitDocuments c    -> service.submitDocuments(app, c.data());
    case Confirm c            -> service.confirm(app, c.data());
    case Cancel c             -> service.cancel(app, c.data());
  };
  return ResponseEntity.ok().eTag(updated.etag()).body(LoanApplicationDto.from(updated));
}
```

**Option A-(ii) server binding: one handler behind three concrete contract paths.**

```java
// ILLUSTRATIVE - Option A-(ii) server: one handler, three concrete contract paths
@PutMapping("/loan-applications/{id}/steps/{step}")
ResponseEntity<LoanApplicationDto> putStep(@PathVariable UUID id, @PathVariable String step,
                                           @RequestHeader(name="If-Match", required=false) String ifMatch,
                                           @RequestBody JsonNode body) {
  StepDef def = steps.byPathSegment(step)
      .orElseThrow(() -> new UnknownStepException(step));     // -> 404 (custom; see Q3)
  Object payload = mapper.treeToValue(body, def.payloadType()); // unknown/invalid fields -> 400
  var violations = validator.validate(payload);                // Bean Validation -> 400 errors[]
  ...
}
```

Alternatively, use three typed methods (`@PutMapping(".../steps/income") putIncome(@Valid @RequestBody IncomeData d)`). This mirrors generated server interfaces most directly.

### Gaps
- I did not find an authoritative source ranking envelope vs flat for command bodies. The trade-offs above are inference.
- I did not verify which generators accept `const` as a discriminator-value carrier versus requiring a single-value `enum`.

---

## Q3. Status-code mapping and problem+json examples (unknown step/action, body/step mismatch, not allowed in state, validation failure, stale and missing If-Match)

### Takeaway
Recommended mapping:

| Case | Option A | Option B |
|---|---|---|
| Unknown step | **404** (the URI identifies no resource) | n/a |
| Unknown action | n/a | **400** (the body violates the contract's `oneOf`/enum) |
| Body/step mismatch (A-(i) only) | **400** | n/a |
| Field validation failure | **400** with `errors[]` (use **422** only for semantically invalid but schema-valid content) | same |
| Not allowed in the current workflow state | **409** | **409** |
| Stale `If-Match` | **412** | **412** |
| Missing `If-Match` | **428** | **428** |

Spring's defaults return 400 for path-variable type mismatch, so "unknown step → 404" needs an explicit handler.

### Cited Findings
**RFC status codes and conditional requests**
- [Official/Spec] 400 Bad Request: the server cannot or will not process the request due to something perceived to be a client error (e.g., malformed request syntax). — [RFC 9110 §15.5.1](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.1)
- [Official/Spec] 404 Not Found: the origin server did not find a current representation for the target resource, or is not willing to disclose that one exists. — [RFC 9110 §15.5.5](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.5)
- [Official/Spec] 409 Conflict: the request could not be completed due to a conflict with the current state of the target resource. — [RFC 9110 §15.5.10](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.10)
- [Official/Spec] 412 Precondition Failed: one or more conditions in the request header fields evaluated to false. — [RFC 9110 §15.5.13](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.13)
- [Official/Spec] 422 Unprocessable Content: the content type is understood and the syntax is correct, but the server was unable to process the contained instructions. — [RFC 9110 §15.5.21](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.21)
- [Official/Spec] `If-Match` evaluation uses **strong** comparison. The ETag for writes must therefore be a strong validator (no `W/`). — [RFC 9110 §13.1.1](https://www.rfc-editor.org/rfc/rfc9110.html#section-13.1.1), [§8.8.3.2](https://www.rfc-editor.org/rfc/rfc9110.html#section-8.8.3.2)
- [Official/Spec] 428 Precondition Required: the origin server requires the request to be conditional. It is intended to prevent the "lost update" problem. — [RFC 6585 §3](https://www.rfc-editor.org/rfc/rfc6585.html#section-3)

**RFC 9457 problem details**
- [Official/Spec] The members are `type`, `status`, `title`, `detail` and `instance` (§3.1). Problem types may define extension members (§3.2). The media type is `application/problem+json`. When `type` is absent it defaults to `about:blank`. — [RFC 9457 §3](https://www.rfc-editor.org/rfc/rfc9457.html#section-3)

**Zalando guidelines**
- [Community/opinion] Zalando #182, for `If-Match`: "If no matching entity is found, the operation is supposed a to respond with status code 412 - precondition failed". Its examples show `409 Conflict` for version-number conflicts. — [Zalando #182](https://opensource.zalando.com/restful-api-guidelines/#182)
- [Community/opinion] Zalando #176 "MUST support problem JSON". The changelog notes "clients must be prepared to not receive problem return objects." — [Zalando #176](https://opensource.zalando.com/restful-api-guidelines/#176)
- [Community/opinion] Zalando #109: servers should give error feedback via HTTP 400 for input that violates the API's constraints. — [Zalando #109](https://opensource.zalando.com/restful-api-guidelines/#109)
- [Community/opinion] Zalando also has rules titled "#220 MUST use most specific HTTP status codes" and "#257 SHOULD be careful with interpreting 404 status code". I could not retrieve their bodies (see Gaps). — [Zalando #220](https://opensource.zalando.com/restful-api-guidelines/#220), [#257](https://opensource.zalando.com/restful-api-guidelines/#257)

**Spring defaults**
- [Vendor/Tool docs] Spring MVC's `DefaultHandlerExceptionResolver` maps `TypeMismatchException` (for example a path variable that cannot convert to an enum), `HttpMessageNotReadableException` (including Jackson unknown or missing type id) and `MethodArgumentNotValidException` to **400**. A missing required header (`MissingRequestHeaderException`) is also 400. So 404 for an unknown step and 428 for a missing If-Match need explicit handling. — [Spring Framework DefaultHandlerExceptionResolver javadoc](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/web/servlet/mvc/support/DefaultHandlerExceptionResolver.html) (not re-fetched this session)

### Inferences
- **Unknown step in A → 404.** `/steps/salary` is a URI naming a sub-resource that does not exist, which is exactly RFC 9110 §15.5.5. With A-(ii) this falls out naturally, since the path is not in the contract.
  - 400 is defensible only if `{step}` is treated as a parameter rather than a resource identifier.
  - If you bind `{step}` to a Java enum, Spring returns 400 by default. Bind it as `String` and look it up, or add an `@ExceptionHandler` for that case.
- **Unknown action in B → 400.** The target resource (`/actions`) exists, and the body fails the published schema (no `oneOf` branch matches; §4.8.25.4 says validation SHOULD fail). Use 422 only if your house rule is "schema-valid but semantically wrong → 422".
- **Body/step mismatch (A-(i) only) → 400** with a dedicated problem type. The mismatch is a contract violation known before any state is read. A-(ii) and B cannot have this error.
- **Not allowed in current state → 409** in both options. Include `currentStep` and `allowedActions` as RFC 9457 extension members so clients can recover.
- **Ordering:**
  1. 428 (missing If-Match)
  2. 404 (application unknown)
  3. 400 (body or schema)
  4. 412 (stale ETag)
  5. 409 (state)
  6. 422 (business rules)

  One convention is to check 412 before the 400 for body validation, so clients do not fix a body only to hit 412. Either order is defensible; document it.
- **Camunda 8 linkage:** the API should evaluate 409 against its own projection of the process state (currentStep or allowed actions derived from the active user task). Camunda's own error responses, such as a task already completed, should be translated into the 409 or 412 problem types and not leaked raw. Camunda API error codes were not researched here.

### Illustrative examples: requests and responses (ILLUSTRATIVE)

**1. Success.**

A-(ii):
```http
PUT /loan-applications/9f1c.../steps/income HTTP/1.1
Content-Type: application/json
If-Match: "7"

{"employmentType":"SALARIED","monthlyIncome":85000,"currency":"THB"}
```

B, same effect:
```http
POST /loan-applications/9f1c.../actions HTTP/1.1
Content-Type: application/json
If-Match: "7"

{"action":"SUBMIT_INCOME","data":{"employmentType":"SALARIED","monthlyIncome":85000,"currency":"THB"}}
```

Response (both):
```http
HTTP/1.1 200 OK
Content-Type: application/json
ETag: "8"

{"id":"9f1c...","status":"IN_PROGRESS","currentStep":"DOCUMENTS",
 "steps":[{"step":"PERSONAL_INFO","state":"COMPLETED","completedAt":"2026-12-15T09:12:00Z"},
          {"step":"INCOME","state":"COMPLETED","completedAt":"2026-12-15T09:20:41Z"},
          {"step":"DOCUMENTS","state":"PENDING"},{"step":"CONFIRM","state":"PENDING"}],
 "allowedActions":["SUBMIT_DOCUMENTS","SUBMIT_INCOME","CANCEL"]}
```

**2. Wrong step for the current state** (for example DOCUMENTS submitted while currentStep = PERSONAL_INFO). Both A and B return:
```http
HTTP/1.1 409 Conflict
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/step-not-allowed",
 "title":"Step not allowed in current state","status":409,
 "detail":"DOCUMENTS cannot be submitted while current step is PERSONAL_INFO.",
 "instance":"/loan-applications/9f1c.../steps/documents",
 "currentStep":"PERSONAL_INFO","allowedActions":["SUBMIT_PERSONAL_INFO","CANCEL"]}
```

**3. Body/step mismatch** (A-(i) only):
```http
PUT /loan-applications/9f1c.../steps/income  {"stepType":"documents","documentIds":["..."]}

HTTP/1.1 400 Bad Request
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/step-mismatch","title":"Body does not match step",
 "status":400,"detail":"Path step 'income' but body stepType 'documents'.",
 "errors":[{"pointer":"/stepType","detail":"must equal path segment 'income'"}]}
```

**4a. Unknown step (A):**
```http
PUT /loan-applications/9f1c.../steps/salary

HTTP/1.1 404 Not Found
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/unknown-step","title":"Unknown step","status":404,
 "detail":"No step 'salary'. Known steps: personal-info, income, documents."}
```

**4b. Unknown action (B):**
```http
POST /loan-applications/9f1c.../actions  {"action":"SUBMIT_SALARY","data":{}}

HTTP/1.1 400 Bad Request
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/unknown-action","title":"Unknown action","status":400,
 "detail":"'SUBMIT_SALARY' is not a valid action.",
 "errors":[{"pointer":"/action","detail":"must be one of SUBMIT_PERSONAL_INFO, SUBMIT_INCOME, SUBMIT_DOCUMENTS, CONFIRM, CANCEL"}]}
```

**5. Validation failure** (both; the pointer is `/monthlyIncome` in A and `/data/monthlyIncome` in B):
```http
HTTP/1.1 400 Bad Request
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/validation-failed","title":"Request body is invalid",
 "status":400,"errors":[
   {"pointer":"/data/monthlyIncome","detail":"must be greater than 0"},
   {"pointer":"/data/currency","detail":"must match ^[A-Z]{3}$"},
   {"pointer":"/data/bonus","detail":"unknown property"}]}
```

**6. Stale If-Match:**
```http
HTTP/1.1 412 Precondition Failed
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/stale-etag","title":"Application was modified","status":412,
 "detail":"If-Match \"7\" does not match current ETag \"9\". GET the application and retry."}
```

**7. Missing If-Match:**
```http
HTTP/1.1 428 Precondition Required
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/if-match-required","title":"If-Match header required",
 "status":428,"detail":"Writes to a loan application must be conditional (send If-Match with the current ETag)."}
```

**Spring mapping sketch:**
```java
// ILLUSTRATIVE - mapping to ProblemDetail in Spring (Framework 7 / Boot 4)
@RestControllerAdvice
class ProblemAdvice extends ResponseEntityExceptionHandler {
  @ExceptionHandler(UnknownStepException.class)        ProblemDetail unknownStep(UnknownStepException e) {
    var p = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    p.setType(URI.create("https://api.example.com/problems/unknown-step")); return p; }
  @ExceptionHandler(PreconditionRequiredException.class) ProblemDetail ifMatchRequired() {
    var p = ProblemDetail.forStatus(HttpStatus.PRECONDITION_REQUIRED);
    p.setType(URI.create("https://api.example.com/problems/if-match-required")); return p; }
  @ExceptionHandler(StateConflictException.class)      ProblemDetail conflict(StateConflictException e) {
    var p = ProblemDetail.forStatus(HttpStatus.CONFLICT);
    p.setType(URI.create("https://api.example.com/problems/step-not-allowed"));
    p.setProperty("currentStep", e.currentStep()); p.setProperty("allowedActions", e.allowedActions()); return p; }
  // override handleHttpMessageNotReadable: inspect cause for Jackson InvalidTypeIdException -> unknown-action (400)
  // override handleMethodArgumentNotValid: map FieldErrors -> errors[{pointer, detail}]
}
```

### Gaps
- RFC 9110, 9457 and 6585 wording above is paraphrased from the cited sections. The pages were not re-fetched this session, so the report writer should spot-check the exact quotes.
- The bodies of Zalando rules #220 and #257, and the Zalando status-code table entries for 404, 409, 422 and 428, could not be retrieved; the fetched page was truncated in those regions.
- No authoritative source settles "unknown step: 404 vs 400" or "unknown action: 400 vs 422". These are reasoned conventions.

---

## Q4. Code-generation fidelity (late 2026), springdoc output for `@JsonTypeInfo`/`@JsonSubTypes`, and breaking-change detection (oasdiff)

### Takeaway
- **Code generation:** openapi-generator (latest **v7.28.0**, 26 Nov) still marks `oneOf`/`anyOf`/`allOf` as ✗ in the Schema Support feature tables for `spring` and `typescript-fetch`. Even so, it has Spring-specific `oneOf` support (`useOneOfInterfaces`, default true) and a `useSpringBoot4` option. Recent releases keep fixing `oneOf` and discriminator bugs, so `oneOf` + `discriminator` + `mapping` works for common cases but should be regression-tested per release.
- **springdoc:** for code-first, springdoc 3.x (Boot 4) has a **polymorphic model converter**, enabled by default, that emits `oneOf` unions. Issue #3103 ("@JsonSubTypes and oneOf don't work together") was closed as **invalid** with no code change, and #2655 was closed as **not reproducible**. The safest path for a precise B contract is **contract-first** (hand-written YAML → generate interfaces).
- **oasdiff:** v1.45.0 has explicit `one-of` and `discriminator` checks.

### Cited Findings
**openapi-generator, Spring generator**
- [Vendor/Tool docs] Options:
  - `useOneOfInterfaces` (default `true`): "whether to use a java interface to describe a set of oneOf options"
  - `useSpringBoot3` (default `true`)
  - `useSpringBoot4` (default `false`): "Generate code and provide dependencies for use with Spring Boot 4.x."
  - `useBeanValidation` (default `true`)
  - `legacyDiscriminatorBehavior` (default `false`): "Set to false for generators with better support for discriminators."
  - `discriminatorCaseSensitive` (default `true`, "only works for Java API client")
  - vendor extension `x-discriminator-value`

  — [openapi-generator docs: spring](https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/spring.md)
- [Vendor/Tool docs] The Spring generator Schema Support table shows Composite ✓, Polymorphism ✓, but Union ✗, allOf ✗, anyOf ✗, oneOf ✗, not ✗. Global feature ParameterStyling is ✗. — [openapi-generator docs: spring](https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/spring.md)
- [Vendor/Tool docs] The fetch tool flagged that the `legacyDiscriminatorBehavior` description says Java has the behaviour enabled by default, which does not match its listed default of `false`. The docs are internally inconsistent here. — same page

**openapi-generator, typescript-fetch**
- [Vendor/Tool docs] Same feature table (oneOf/anyOf/allOf ✗; Composite and Polymorphism ✓). With `legacyDiscriminatorBehavior=false`, "Codegen validates that oneOf and anyOf schemas contain the required discriminator." — [openapi-generator docs: typescript-fetch](https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/typescript-fetch.md)

**openapi-generator releases**
- [Vendor/Tool docs] Latest release **v7.28.0** (26 Nov; the year is not shown on the page, presumably 2026). Its notes include:
  - "fix(java): useOneOfDiscriminatorLookup is ignored in validateJsonElement"
  - "fix(java): don't emit unqualified enum default for discriminator ref-to-property"
  - "[Java][microprofile] Add Jackson3 support"

  v7.27.0 includes "[Java][Spring] useRecords: oneOf members as records" and "[typescript] Fix missing model imports for container types in oneOf schemas". v7.26.0 includes "fix(core) handle mismatching discriminatorType in oneOf interfaces" and "[typescript-fetch] Preserve nullable primitive oneOf branches". — [openapi-generator releases](https://github.com/OpenAPITools/openapi-generator/releases)
- [Community/opinion] Issue #24606 reports the kotlin-server generator emitting no Jackson type mappings for `oneOf` + discriminator in 7.24.0 ("no Creators" error). — [openapi-generator #24606](https://github.com/OpenAPITools/openapi-generator/issues/24606)

**springdoc**
- [Vendor/Tool docs] Compatibility: "`springdoc-openapi 3.x` is compatible with `spring-boot 4`". Spring Boot 4.1.x pairs with springdoc 3.1.x–3.2.x, and 4.2.x with 3.2.1–3.3.x. — [springdoc FAQ](https://springdoc.org/faq.html)
- [Vendor/Tool docs] `springdoc.api-docs.version` defaults to `openapi_3_1`. Related properties:
  - `springdoc.model-converters.polymorphic-converter.enabled` (default `true`)
  - `springdoc.model-converters.polymorphic-converter.one-of-as-ref` (default `false`): "To emit the `oneOf` unions discovered by the polymorphic model converter as reusable component schemas … referenced through `$ref`, instead of repeating them inline"
  - `...one-of-ref-suffix` (default `Variant`)

  — [springdoc properties](https://springdoc.org/properties.html)
- [Community/opinion] Issue #3103, "@JsonSubTypes and oneOf don't work together":
  - Opened 5 Oct 2025.
  - The reporter said `@JsonTypeInfo` + `@JsonSubTypes` produced an `allOf` composition and not `oneOf`, and that adding `@Schema(oneOf=…)` produced an invalid or circular schema.
  - Closed 30 Oct 2025, labelled "invalid", with no linked fix.
  - A contributor noted the `allOf` structure "technically is almost the exact polymorphic relation of a `oneOf`."

  — [springdoc #3103](https://github.com/springdoc/springdoc-openapi/issues/3103)
- [Community/opinion] Issue #2655 reported infinitely nested `oneOf`/`allOf` when combining `@JsonSubTypes` with `@Schema(oneOf=…)` (2.1.0–2.6.0). It was closed 22 Sep 2024 as "Not reproducible". — [springdoc #2655](https://github.com/springdoc/springdoc-openapi/issues/2655)
- [Vendor/Tool docs] The springdoc FAQ has no section on polymorphism or discriminators. Its only `oneOf` mention concerns overloaded endpoints. — [springdoc FAQ](https://springdoc.org/faq.html)

**oasdiff**
- [Vendor/Tool docs] oasdiff checker **v1.45.0** check IDs:
  - `request-body-one-of-added` / `-removed`
  - `request-property-one-of-added` / `-removed`
  - `response-body-one-of-added` / `-removed`
  - `response-property-one-of-added` / `-removed`
  - `request-body-wrapped-in-one-of`, `response-body-wrapped-in-one-of`
  - `request-body-discriminator-added` / `-removed` / `-property-name-changed`
  - `request-body-discriminator-mapping-added` / `-deleted` / `-changed` (and `request-property-discriminator-*` equivalents)
  - `request-parameter-enum-value-added` / `-removed`
  - `response-property-enum-value-added`
  - `request-parameter-x-extensible-enum-value-removed`

  — [oasdiff checker (pkg.go.dev)](https://pkg.go.dev/github.com/oasdiff/oasdiff/checker)
- [Community/opinion] Optic: adding a `oneOf` variant is acceptable in a request but can be breaking in a response. — [Optic: breaking changes in complex schemas](https://useoptic.com/blog/advanced-breaking-changes)

**Zalando on enums**
- [Community/opinion] Zalando #112: "JSON schema `enum` is per definition a closed set of values". It recommends an open-ended list via `examples` and says implementations should accept only values listed in `examples`. #107: for output, "enum ranges cannot be extended". #108: clients should "either be agnostic or provide default behavior for unknown values." — [Zalando #112](https://opensource.zalando.com/restful-api-guidelines/#112), [#107](https://opensource.zalando.com/restful-api-guidelines/#107), [#108](https://opensource.zalando.com/restful-api-guidelines/#108)

### Inferences
- **Evolution cost:**
  - In **A-(ii)**, adding a step adds a new path. This is non-breaking for existing clients; oasdiff treats new endpoints as additions.
  - In **A-(i)**, adding a step adds a path-param enum value (`request-parameter-enum-value-added`) and a request `oneOf` variant (`request-body-one-of-added`). Both are generally non-breaking for requests.
  - In **B**, adding an action adds a request `oneOf` variant plus a discriminator mapping (`request-body-discriminator-mapping-added`), also non-breaking for requests.
  - **In all three options, the response `allowedActions`/`currentStep` enum grows** (`response-property-enum-value-added`). This is the real compatibility risk for clients with exhaustive switches. Per Zalando #108/#112, model those response enums as open-ended, or document that clients must tolerate unknown values.
- **Codegen typing:**
  - **A-(ii)** gives the best fidelity everywhere: one plain DTO per operation, with no `oneOf` at all.
  - **B** depends on each generator's `oneOf` + discriminator support. The "✗" for `oneOf` in the feature tables, contrasted with the dedicated `oneOf` options and the steady stream of `oneOf` fixes, suggests support is real but partial. Pin the generator version and add a contract test that round-trips every variant.
- **springdoc code-first:** current docs show a default-on polymorphic converter that emits `oneOf`. The #3103 behaviour (`allOf` output) may therefore depend on version and configuration. Snapshot-test `/v3/api-docs` in CI against the hand-written contract, or go contract-first.

### Gaps
- I did not run openapi-generator 7.28.0 or springdoc 3.1.x/3.2.x against these examples. The actual emitted Java, TypeScript or OpenAPI output for the B schema is unverified.
- The detailed behaviour of `useOneOfInterfaces` (for example whether it emits `@JsonTypeInfo`/`@JsonSubTypes` on the generated interface) is not documented on the options page. Verify by generating.
- I did not research other TypeScript generators (openapi-typescript, Orval, Kiota) in depth. A search hit shows openapi-typescript work on discriminators ([openapi-ts PR #1574](https://github.com/openapi-ts/openapi-typescript/pull/1574)), but its contents were not verified.
- The oasdiff severity (ERR, WARN or INFO) of each `one-of` and `discriminator` check was not retrieved. Only the IDs were.

---

## Q5. Runtime JSON Schema validation for truly dynamic steps (`GET /loan-applications/{id}/steps/{step}/schema`) and Java validator libraries

### Takeaway
If step payloads must be configurable without redeploying the contract, you can serve per-step JSON Schema 2020-12 documents and validate at runtime with **networknt json-schema-validator**. Use the **3.x** line (3.0.9: Java 17+, Jackson 3, fits Boot 4) or **2.x** (2.0.4: Jackson 2). Draft 2020-12 is its default dialect. The trade-off: the OpenAPI body becomes opaque (`data: object`), and you lose typed codegen and oasdiff coverage of step payloads.

### Cited Findings
- [Vendor/Tool docs] The networknt README lists two release lines: "2.x.x — Compatible with Java 8+ and Jackson 2.x" (2.0.4) and "3.x.x — Compatible with Java 17+ and Jackson 3.x" (3.0.9). Maven coordinates are `com.networknt:json-schema-validator`. It supports drafts V4, V6, V7, 2019-09 and 2020-12, and uses 2020-12 as the default when no `$schema` is given. — [networknt/json-schema-validator](https://github.com/networknt/json-schema-validator)
- [Vendor/Tool docs] The current API uses `SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12, …)` or `SchemaRegistry.withDialect(Dialects.getDraft202012())`, then `schemaRegistry.getSchema(SchemaLocation.of(...))` and `schema.validate(input, InputFormat.JSON, executionContext -> …)`, which returns `List<Error>`. The older `JsonSchemaFactory` is not shown in the current README. — [networknt README](https://github.com/networknt/json-schema-validator)
- [Vendor/Tool docs] Since 2019-09, `format` is annotation-only by default. Enable assertions with `executionConfig.formatAssertionsEnabled(true)`. Output formats are Default, Boolean, Flag, List and Hierarchical. — [networknt README](https://github.com/networknt/json-schema-validator)
- [Official/Spec] JSON Schema 2020-12 defines `const`, `enum`, `if/then/else` and `unevaluatedProperties`. — [Core](https://json-schema.org/draft/2020-12/json-schema-core), [Validation](https://json-schema.org/draft/2020-12/json-schema-validation)

### Inferences
- **Contract shape for the dynamic variant:**
  - Use `PUT /loan-applications/{id}/steps/{step}` (or B with `data`) with `data: {type: object}` in OpenAPI.
  - Add `GET /loan-applications/{id}/steps/{step}/schema` returning `200 application/schema+json` with its own `ETag` / `Cache-Control`, and a versioned `$id` (for example `https://api.example.com/schemas/loan/income/v3`).
  - The server validates the body against the **same** document it serves. Validation errors map to the Q3 `validation-failed` problem, with `pointer` taken from the validator's instance location.
- **Use it only for genuinely dynamic steps.** For the fixed PERSONAL_INFO / INCOME / DOCUMENTS set, the static OpenAPI schemas give codegen and oasdiff for free. A hybrid also works: generate the static OpenAPI component schemas and the runtime schema files from the same source JSON Schema files.
- **Jackson line:** Spring Boot 4 defaults to Jackson 3, which points to networknt **3.x**. The basis is the README's Jackson 3 statement, and I am assuming the Boot 4 Jackson default.

### Illustrative examples (ILLUSTRATIVE; verify method names against the networknt 3.0.x README)

**Runtime schema endpoint.**
```http
GET /loan-applications/9f1c.../steps/income/schema HTTP/1.1

HTTP/1.1 200 OK
Content-Type: application/schema+json
ETag: "income-v3"
Cache-Control: max-age=300

{"$schema":"https://json-schema.org/draft/2020-12/schema",
 "$id":"https://api.example.com/schemas/loan/income/v3",
 "type":"object","required":["employmentType","monthlyIncome","currency"],
 "properties":{"employmentType":{"enum":["SALARIED","SELF_EMPLOYED","UNEMPLOYED"]},
               "monthlyIncome":{"type":"number","exclusiveMinimum":0},
               "currency":{"type":"string","pattern":"^[A-Z]{3}$"}},
 "unevaluatedProperties":false}
```

**Server-side validation with networknt 3.x.**
```java
// ILLUSTRATIVE - networknt json-schema-validator 3.x (Jackson 3, Java 17+)
SchemaRegistry registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
Schema schema = registry.getSchema(SchemaLocation.of("classpath:schemas/loan/income-v3.json"));
List<Error> errors = schema.validate(requestJson, InputFormat.JSON,
    ctx -> ctx.executionConfig(cfg -> cfg.formatAssertionsEnabled(true)));
if (!errors.isEmpty()) {
  throw new ValidationProblemException(errors.stream()
      .map(e -> new FieldError(e.getInstanceLocation().toString(), e.getMessage())) // -> errors[].pointer/detail
      .toList());
}
```

### Gaps
- I did not verify the exact class and method signatures in networknt 3.0.9 (`Error` accessor names, builder lambda shapes). The snippet follows README naming but must be compiled to confirm.
- I did not check whether networknt supports the OpenAPI `discriminator` keyword in 3.x, or how other Java 2020-12 validators compare (e.g., json-sKema, Justify, or OpenAPI request validators like Atlassian swagger-request-validator). No sources were gathered on these.
- `application/schema+json` as the media type for serving schemas is standard JSON Schema practice, but its exact registration status was not re-verified this session.
