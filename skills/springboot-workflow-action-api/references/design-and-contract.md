# Design and contract reference

Contents:
1. Concepts behind the design (with sources)
2. HTTP contract: endpoints, headers, examples
3. Error catalogue
4. Anti-patterns
5. Boot 3 adaptation (untested)
6. Sources

## 1. Concepts behind the design

| Concept | Where it shows up | Source |
|---|---|---|
| Task-based command | `action` names a task (`SUBMIT_INCOME`), the client never PATCHes `status` | Microsoft CQRS pattern: commands like "Book hotel room", not "Set ReservationStatus to Reserved" |
| CQRS caution | read model is a plain view of the same table, no separate read store | Fowler, CQRS: most systems don't need full CQRS |
| Command Message | the `{action, data}` envelope | Hohpe/Woolf, Enterprise Integration Patterns: Command Message |
| Aggregate = consistency boundary | one action changes one aggregate in one transaction; `@Version` guards it | Fowler, DDD_Aggregate: transactions should not cross aggregate boundaries |
| Ports and adapters | `WorkflowPort` in application, Camunda adapter outside | Cockburn, Hexagonal Architecture |
| Transactional outbox | Spring Modulith writes the event publication in the business transaction | microservices.io Transactional outbox; Spring Modulith events reference |
| Problem Details | `type`, `title`, `status`, `detail` + extensions `errors`, `currentStatus`, `supportedActions` | RFC 9457 (clients must ignore unknown extensions; `type` defaults to about:blank) |
| Conditional requests | ETag = `@Version`, `If-Match` strong comparison, 412 | RFC 9110 §13.1.1, §13.2.2 |
| Precondition required | missing `If-Match` → 428 | RFC 6585 §3 (and §7.1: clients can't rely on 428 alone, so also keep `@Version`) |
| Idempotency-Key | scoped key, fingerprint, 422 on reuse with different payload, expiration policy documented | draft-ietf-httpapi-idempotency-key-header-09 |
| Transitions as data | `allowedActions` in each response | Jira Cloud REST `GET/POST /issue/{key}/transitions` |
| Counterpoint | "MUST avoid actions — think about resources" | Zalando RESTful API Guidelines #138 |

## 2. HTTP contract

| Method | Path | Purpose | Required headers | Success |
|---|---|---|---|---|
| POST | `/{resources}` | open a new record in the first status | – | 201 + `Location` + `ETag: "0"` |
| GET | `/{resources}/{id}` | status, data, `allowedActions` for this caller | – | 200 + `ETag` |
| POST | `/{resources}/{id}/actions` | perform one allowed action | `If-Match`, `Idempotency-Key` | 200 + new `ETag` (+ `Idempotent-Replayed: true` on replay, a project convention) |

Request and response from the reference project (measured):

```http
POST /loan-applications/…/actions
If-Match: "0"
Idempotency-Key: key-1-abcdef
Content-Type: application/json

{"action":"SUBMIT_PERSONAL_INFO","data":{"fullName":"Alice A.","birthDate":"1990-04-01"}}

HTTP/1.1 200
ETag: "1"

{"id":"…","status":"PERSONAL_INFO_SUBMITTED","version":1,"fullName":"Alice A.","birthDate":"1990-04-01",
 "monthlyIncome":null,"employerName":null,"documentIds":[],"confirmedAt":null,
 "allowedActions":[{"action":"SUBMIT_PERSONAL_INFO","method":"POST","href":"/loan-applications/…/actions"},
                   {"action":"SUBMIT_INCOME","method":"POST","href":"/loan-applications/…/actions"},
                   {"action":"CANCEL","method":"POST","href":"/loan-applications/…/actions"}]}
```

`allowedActions` = transitions open from the current status ∩ actions whose `allowedRoles` include one of the caller's roles. In DRAFT an applicant sees `[SUBMIT_PERSONAL_INFO, CANCEL]` and an officer sees `[CANCEL]`.

Idempotency-Key format used by the reference: `[A-Za-z0-9_\-:.]{8,128}`, validated with `@Pattern` on the header parameter.

## 3. Error catalogue

All errors are `application/problem+json`. The `type` values are relative to a base such as `https://api.example.com/problems/`.

| Status | type | When | Extensions |
|---|---|---|---|
| 400 | `unknown-action` | `action` not in the catalogue | `supportedActions` |
| 400 | `invalid-payload` | envelope invalid, `data` wrong type, unknown field, Bean Validation failure, bad `Idempotency-Key` format | `errors[]` with `pointer` (e.g. `/data/monthlyIncome`, `/action`) or `header` |
| 400 | (Spring default, no type) | `Idempotency-Key` header missing | override `handleServletRequestBindingException` to add a type |
| 403 | `forbidden-action` | caller's roles can't perform this action | – |
| 404 | `not-found` | no such id, or not visible to this caller | – |
| 409 | `action-not-allowed` | action not allowed from the current status | `action`, `currentStatus` |
| 409 | `concurrent-request` | idempotency record PK clash (safety net; in practice the race ends as 412) | – |
| 412 | `stale-version` | `If-Match` mismatch or lost race at flush | `ETag` header with current version |
| 422 | `idempotency-key-reused` | same scoped key, different fingerprint | – |
| 428 | `precondition-required` | `If-Match` missing | – |

Measured examples:

```json
{"type":"https://api.example.com/problems/action-not-allowed","title":"Action not allowed in current status",
 "status":409,"detail":"Action SUBMIT_INCOME is not allowed when status is DRAFT",
 "instance":"/loan-applications/…/actions","action":"SUBMIT_INCOME","currentStatus":"DRAFT"}

{"type":"https://api.example.com/problems/invalid-payload","title":"Invalid request payload","status":400,
 "detail":"Request payload is invalid","instance":"/loan-applications/…/actions",
 "errors":[{"pointer":"/data/birthDate","detail":"must be a past date"},
           {"pointer":"/data/fullName","detail":"must not be blank"}]}

{"type":"https://api.example.com/problems/invalid-payload","title":"Invalid request","status":400,
 "detail":"Request is invalid","errors":[{"header":"Idempotency-Key","detail":"must match \"[A-Za-z0-9_\\-:.]{8,128}\""}]}
```

## 4. Anti-patterns

| Don't | Why |
|---|---|
| `@JsonTypeInfo` on the envelope so Jackson picks the subtype | binding happens before the role check, and an unknown action becomes a Jackson error that is hard to map to `unknown-action` |
| `PATCH {"status":"CONFIRMED"}` | the client decides transitions; breaks the task-based command idea |
| Calling the engine client inside the use-case `@Transactional` | the engine sees a change that may roll back, and there is no way to take it back |
| Reading status from Camunda to compute `allowedActions` | Camunda 8 query APIs are eventually consistent; keep your own projection |
| Class-level `@Validated` on controllers | AOP `ConstraintViolationException` instead of a 400 |
| Jackson 2 `ObjectMapper` in a Boot 4 app | Jackson 3 is the default; Jackson 2 support is deprecated (`spring-boot-jackson2`, `spring.jackson2.*`) |
| Fingerprinting only `data` | the same key could be reused for a different action undetected |
| `save()` before building the response | ETag lags the database (measured) |

## 5. Boot 3 adaptation (not tested; state this to the user)

| Concern | Boot 4 (reference) | Boot 3.x |
|---|---|---|
| Jackson packages | `tools.jackson.*`, `JsonMapper` bean | `com.fasterxml.jackson.*`, `ObjectMapper` bean |
| Strict copy | `jsonMapper.rebuild().enable(...).build()` | `objectMapper.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)` |
| Exceptions | `JacksonException` is unchecked; `getPath()` | `JsonProcessingException` is checked; use `JsonMappingException.getPath()` |
| Sorted fingerprint | `JsonNodeFeature.WRITE_PROPERTIES_SORTED` | same feature exists in recent 2.x (verify the version), or sort keys manually |
| Web starter | `spring-boot-starter-webmvc` | `spring-boot-starter-web` |
| 422 constant | `HttpStatus.UNPROCESSABLE_CONTENT` | `HttpStatus.UNPROCESSABLE_ENTITY` |
| Test bean override | `@MockitoBean` | `@MockitoBean` (Boot 3.4+) or `@MockBean` |
| Camunda starter | `camunda-spring-boot-starter` 8.10 (bundles Boot 4.1.x) | the Spring Boot 3 module of the starter; check Camunda docs "Dedicated Spring Boot 3 and 4 modules" |
| Spring Modulith | 2.x | 1.x (`@ApplicationModuleListener` and the JPA outbox exist; the FAILED/RESUBMITTED lifecycle is 2.0+) |

## 6. Sources

- Microsoft CQRS: https://learn.microsoft.com/en-us/azure/architecture/patterns/cqrs
- Fowler CQRS: https://martinfowler.com/bliki/CQRS.html · DDD Aggregate: https://martinfowler.com/bliki/DDD_Aggregate.html
- EIP Command Message: https://www.enterpriseintegrationpatterns.com/patterns/messaging/CommandMessage.html
- Cockburn Hexagonal: https://alistair.cockburn.us/hexagonal-architecture/
- Transactional outbox: https://microservices.io/patterns/data/transactional-outbox.html
- Spring Modulith events: https://docs.spring.io/spring-modulith/reference/events.html
- RFC 9457: https://www.rfc-editor.org/rfc/rfc9457.html · RFC 9110: https://www.rfc-editor.org/rfc/rfc9110.html · RFC 6585: https://www.rfc-editor.org/rfc/rfc6585.html
- Idempotency-Key draft: https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/
- Spring MVC validation: https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-validation.html
- Spring MVC error responses: https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html
- Spring Security authorize HTTP requests: https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html
- Spring Boot JSON: https://docs.spring.io/spring-boot/reference/features/json.html
- Jackson 3 migration: https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md
- Zalando guidelines: https://opensource.zalando.com/restful-api-guidelines/
