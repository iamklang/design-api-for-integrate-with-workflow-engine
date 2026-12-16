# Option B reference implementation: measurements and sources (2026-12-15)

Reference project: `reference-impl/` (Spring Boot 4.1.3, Java 21, Spring Modulith 2.2.0, camunda-spring-boot-starter 8.10.0, H2).
Run: `mvn test` → 27 tests, 0 failures (measured 2026-12-15, offline Maven).

## Measured (tests in reference-impl)
- M1 Strict copy of the Boot JsonMapper (`rebuild().enable(FAIL_ON_UNKNOWN_PROPERTIES)`) rejects a field from another action: pointer `/data/documentIds`, detail `Unrecognized property "documentIds" (class ...IncomeData), not marked as ignorable`.
- M2 Type mismatch → pointer `/data/monthlyIncome`, detail `Cannot deserialize value of type java.math.BigDecimal from String "lots"...`.
- M3 Bean Validation container element → `/data/documentIds/1`.
- M4 Jackson stops at the first binding error, so Bean Validation errors on other fields are not reported in the same response (invalid data test: only `/data/monthlyIncome`).
- M5 Class-level `@Validated` on the controller → AOP method validation throws `jakarta.validation.ConstraintViolationException` (surfaced as ServletException "Request processing failed" in MockMvc, i.e. not a 400). Without `@Validated`, Spring MVC built-in method validation raises `HandlerMethodValidationException`; with a direct constraint on a parameter (`@Pattern` on the header), `@Valid @RequestBody` errors ALSO arrive as `HandlerMethodValidationException` (missing `action` came through that handler).
- M6 `repository.save(app)` instead of `saveAndFlush(app)` → response ETag `"0"` after the first action (stale); with `saveAndFlush` → `"1"`.
- M7 New application ETag `"0"` (Hibernate initial @Version).
- M8 `ResponseEntity<ProblemDetail>` from @ExceptionHandler → `application/problem+json`; `instance` = request path (Framework 7.0.11).
- M9 Missing `Idempotency-Key` → Spring default ProblemDetail 400 "Required header 'Idempotency-Key' is not present." with no `type`.
- M10 `@ApplicationModuleListener` ran on thread `task-1` (caller `main`) without `@EnableAsync` in the app. Bytecode: `EventPublicationAutoConfiguration$AsyncEnablingConfiguration` is `@EnableAsync @ConditionalOnMissingBean(AbstractAsyncConfiguration)`.
- M11 Listener throwing → publication status `FAILED`, `completion_date` null; `IncompleteEventPublications.resubmitIncompletePublicationsOlderThan(Duration.ZERO)` re-ran it and completed it.
- M12 Lost race (two transactions on version 0) → `org.springframework.orm.ObjectOptimisticLockingFailureException`.
- M13 camunda-client-java 8.10.0 (javap): `CreateProcessInstanceCommandStep3.businessId(String)` and `PublishMessageCommandStep3.businessId/messageId/timeToLive` exist.
- M14 `JsonNodeFeature.WRITE_PROPERTIES_SORTED` makes the fingerprint independent of key order at every level.
- M15 Same key + same payload → 200, identical body, `Idempotent-Replayed: true`; key-reordered body counts as same; different payload → 422; version stays 1.
- M16 `camunda.client.enabled=false` + `@ConditionalOnProperty` adapter + `@MockitoBean WorkflowPort` → context starts with no broker.
- M17 allowedActions: applicant in DRAFT → [SUBMIT_PERSONAL_INFO, CANCEL]; officer → [CANCEL].
- M18 Officer SUBMIT_PERSONAL_INFO → 403 forbidden-action; other applicant → 404.

## Sources verified this session (web-fetch)
- Microsoft CQRS (task-based commands, "Book hotel room"): https://learn.microsoft.com/en-us/azure/architecture/patterns/cqrs
- Fowler CQRS (risky complexity): https://martinfowler.com/bliki/CQRS.html
- EIP Command Message: https://www.enterpriseintegrationpatterns.com/patterns/messaging/CommandMessage.html
- Fowler DDD Aggregate: https://martinfowler.com/bliki/DDD_Aggregate.html
- Cockburn Hexagonal: https://alistair.cockburn.us/hexagonal-architecture/
- Transactional outbox: https://microservices.io/patterns/data/transactional-outbox.html
- RFC 9457: https://www.rfc-editor.org/rfc/rfc9457.html
- RFC 6585 §3 (428, lost update; §7.1 caveat): https://www.rfc-editor.org/rfc/rfc6585.html#section-3
- Spring Boot JSON (JsonMapper auto-configured): https://docs.spring.io/spring-boot/reference/features/json.html
- Spring Security method security: https://docs.spring.io/spring-security/reference/servlet/authorization/method-security.html
- Failed this round: openjdk.org JEPs (403), jackson-annotations 2.20 javadoc (404), Jira REST v3 page (empty), partial: Jakarta Validation/Persistence specs, Camunda routing-events page.
- Carried over from the A vs B validation round: Spring Modulith events, Spring Security authorize-http-requests, Jackson 3 migration guide, Camunda messages, idempotency draft-09, Zalando #138/#141, Kubernetes/Stripe/GitHub precedents.

## Validation round 2 (2026-12-15)
Measured (now 29 tests):
- M19 Two concurrent requests, same Idempotency-Key and If-Match "0", 5 rounds: always one `ok` + one `ObjectOptimisticLockingFailureException` (→ 412). The idempotency_record PK (→ 409) is never reached.
- M20 Spring Security 7 on Boot 4.1.3: `requestMatchers(String)` builds `PathPatternRequestMatcher`; `dispatcherTypeMatchers(ERROR)` builds `DispatcherTypeRequestMatcher`.
Official checks:
- Spring Framework validation docs: "remove the class level @Validated annotation from the controller" to use built-in method validation; method validation "supersedes" per-parameter validation (does not name @RequestBody).
- Spring Security 7.2 authorize-http-requests still says "Ant is the default language" (conflicts with migration guide and measurement); recommends permitting ERROR dispatches.
- Camunda business ID uniqueness is opt-in: `camunda.process-instance-creation.business-id-uniqueness-enabled`; duplicate → ALREADY_EXISTS (409).
- Camunda `camunda.client.enabled`: "If disabled, the client bean is not created."
- Idempotency draft-09: fingerprint computation is up to the resource; partial fingerprint treats requests differing outside it as the same; expiration policy SHOULD be defined and published.
- Spring Modulith: `spring.modulith.events.completion-mode` UPDATE/DELETE/ARCHIVE; ABANDONED status since 2.2; docs silent on @EnableAsync.
- Spring Boot JSON: Jackson 2 support deprecated (`spring-boot-jackson2`, `spring.jackson2.*`).
- RFC 9110 §13.1.1 strong comparison MUST; 412 is MAY there, §13.2.2 excepts already-succeeded requests. RFC 9457 type defaults to about:blank.

## Skill test round (2026-12-16)
Measured (now 30 tests):
- M21 Spring Modulith 2.2.0 `JpaEventPublication.serializedEvent` carries only `@Column(nullable=false)` (javap), so Hibernate DDL creates `serialized_event CHARACTER VARYING(255)` on H2 (information_schema). Publishing a 2,000-char `ActionAccepted` fails with `Value too long for column "SERIALIZED_EVENT CHARACTER VARYING(255)"` (SQLState 22001) without `META-INF/orm.xml`; with the orm.xml override (length 2147483647 → CHARACTER LARGE OBJECT) the new test `outboxStoresEventsLongerThan255Characters` passes and the full suite is 30/30. Found by the skill's merchant-onboarding eval run, whose SUBMIT/REJECT events were 266–274 chars. Note: run the negative control with `mvn clean`; a stale `target/classes/META-INF/orm.xml` otherwise masks the bug.
