# Testing matrix

Port these from `assets/reference-impl/src/test`. The reference has 30 tests, all passing on Boot 4.1.3.

| Test class | Kind | What it proves |
|---|---|---|
| `domain/LoanApplicationTest` | plain JUnit | happy path; skipping a step fails with the exact message; re-submitting the current step works; terminal status has no actions |
| `application/ActionPayloadReaderTest` | plain JUnit (`JsonMapper.builder().build()` + `Validation.buildDefaultValidatorFactory()`) | unknown field → `/data/x`; type mismatch → `/data/x`; Bean Validation pointers sorted; list element → `/data/list/1`; missing `data` treated as `{}` |
| `application/RequestFingerprintTest` | plain JUnit | key order doesn't matter at any depth; a value change changes the hash |
| `application/ActionHandlerRegistryTest` | plain JUnit | registry with a missing handler throws at construction; `If-Match` parsing (strong, weak, list, `*`) |
| `api/LoanActionApiTest` | `@SpringBootTest` + `@AutoConfigureMockMvc` | full flow to the final status + milestone message; `allowedActions` per role; 409; 400 unknown action; 400 missing action (`/action`); 400 invalid data; 428; 412 with current ETag; 400 missing/bad key; replay with identical body + `Idempotent-Replayed`; reordered body counts as same; 422 on different body; 403 wrong role; 404 other owner |
| `adapter/camunda/WorkflowOutboxTest` | `@SpringBootTest` | listener runs after commit on another thread; listener failure → FAILED → resubmit completes; an event over 255 characters is stored |
| `application/OptimisticLockTest` | `@SpringBootTest` + `TransactionTemplate` | lost race → `ObjectOptimisticLockingFailureException` |
| `application/ConcurrencyAndSecurityTest` | `@SpringBootTest` | two concurrent requests with the same key → one ok, one optimistic-lock failure; Spring Security builds `PathPatternRequestMatcher` |

## Helper patterns

- **Actors in MockMvc.** Use `SecurityMockMvcRequestPostProcessors.user("alice").roles("APPLICANT")` (needs `spring-security-test`).
- **Boot 4 test imports.** Use `org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc` (module `spring-boot-webmvc-test`) and `org.springframework.test.context.bean.override.mockito.MockitoBean`.
- **Async listeners.** Verify with `verify(mock, timeout(5000))`. You don't need Awaitility.
- **Fresh keys.** Use a static `AtomicInteger` so each request in a test gets its own `Idempotency-Key`, and keep track of the latest `ETag` from 200 responses.
- **Jackson 3 tree reads.** Use `node.get("x").asString()` and `findValuesAsString("action")`.
- **Never annotate these tests `@Transactional`.** Outbox listeners need a real commit.

Measured outputs worth asserting on:
- the ETag of a new record is `"0"`, and `"1"` after the first action
- unknown-field detail: `Unrecognized property "documentIds" (class ...IncomeData), not marked as ignorable`
- the content type of errors is `application/problem+json`
