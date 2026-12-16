# Camunda 8 hand-off through the Spring Modulith outbox

Read this only when the user wants a workflow engine behind the API.

## Shape

```
use case @Transactional ──► publishEvent(ActionAccepted)      (row in event_publication, same tx)
                         └─► commit
after commit ──► @ApplicationModuleListener WorkflowEventRelay ──► WorkflowPort ──► CamundaWorkflowAdapter ──► CamundaClient
```

Files in `assets/reference-impl`: `application/port/WorkflowPort.java`, `adapter/camunda/CamundaWorkflowAdapter.java` and `adapter/camunda/WorkflowEventRelay.java`, plus the `ActionAccepted` and `LoanApplicationOpened` events in `domain/`.

## Dependencies (Boot 4.1)

```xml
<dependencyManagement><dependencies>
  <dependency><groupId>org.springframework.modulith</groupId><artifactId>spring-modulith-bom</artifactId>
    <version>2.2.0</version><type>pom</type><scope>import</scope></dependency>
</dependencies></dependencyManagement>
<dependency><groupId>org.springframework.modulith</groupId><artifactId>spring-modulith-starter-jpa</artifactId></dependency>
<dependency><groupId>io.camunda</groupId><artifactId>camunda-spring-boot-starter</artifactId><version>8.10.0</version></dependency>
```

The Camunda docs say the 8.10 starter bundles Spring Boot 4.1.x. With Flyway or Liquibase you must create the `event_publication` table yourself; check the Modulith docs for its schema.

## Rules

- **What goes to the engine.** Send only milestones (`notifiesWorkflow = true` in the transition enum). Step drafts stay in the API database.
- **Starting the process.** React to the "opened" event with `newCreateInstanceCommand().bpmnProcessId(...).latestVersion().businessId(id).variables(...)`. Business-ID uniqueness is **opt-in**: set `camunda.process-instance-creation.business-id-uniqueness-enabled` (Self-Managed) or the Hub/Console setting (SaaS). When it is on, a duplicate active root instance is rejected with `ALREADY_EXISTS` (HTTP 409). Because listeners are at-least-once, treat that rejection as success in `startLoanProcess`. This is not measured against a broker, so tell the user to verify it.
- **Milestone messages.** Use `newPublishMessageCommand().messageName(...).correlationKey(id).messageId(eventId).timeToLive(Duration)`. Publishing is fire-and-forget. The message stays in a buffer for its TTL if the process isn't waiting yet. A message with the same name, correlation key and `messageId` is rejected only while the first one is still buffered.
- **Variables.** Pass only what the process needs to route (ids, amounts, flags), not the whole record, so PII stays in the API.
- **Timeouts.** Set `requestTimeout(...)` and call `.send().join()`. An exception makes the publication FAILED and leaves it incomplete.
- **Recovery.** Set `spring.modulith.events.republish-outstanding-events-on-restart=true`, and run a scheduled job or an internal endpoint that calls `IncompleteEventPublications.resubmitIncompletePublicationsOlderThan(Duration)`. Since 2.0 you can also use `FailedEventPublications.resubmit(ResubmissionOptions)`. Measured: after one forced failure, a resubmit completed the publication.
- **Retention.** Set `spring.modulith.events.completion-mode` to `UPDATE` (the default), `DELETE` or `ARCHIVE`. Since 2.2 there is also an `ABANDONED` status for publications you give up on.
- **Column width.** Modulith's JPA entity maps `serialized_event` with a plain `@Column`, so Hibernate DDL creates `VARCHAR(255)`. Keep `META-INF/orm.xml` from the reference (it maps `JpaEventPublication.serializedEvent` to length `Integer.MAX_VALUE`, CLOB on H2 and text on PostgreSQL), or create the table in a migration. The reference test `outboxStoresEventsLongerThan255Characters` fails without it.
- **Async.** `@ApplicationModuleListener` ran on `task-1` without `@EnableAsync`, because Modulith auto-configures it when no `AbstractAsyncConfiguration` bean exists.

## Testing without a broker

```java
@SpringBootTest(properties = "camunda.client.enabled=false")   // docs: "If disabled, the client bean is not created."
class SomeTest {
    @MockitoBean WorkflowPort workflow;                         // adapter has @ConditionalOnProperty(camunda.client.enabled, matchIfMissing=true)
    // verify(workflow, timeout(5000)).publishMessage(eq("...-confirmed"), eq(id), any(), anyMap());
}
```

Don't make these tests `@Transactional`: after-commit listeners never fire if the test rolls back. For BPMN-level tests, use Camunda Process Test (`@CamundaSpringProcessTest`) or Testcontainers. Neither was exercised in the reference project.
