# Merchant onboarding workflow API: Spring Boot 4.1.3 + Camunda 8

สร้าง project เสร็จแล้วที่ `outputs/project/` (Java 21, Maven, Spring Boot 4.1.3, `camunda-spring-boot-starter` 8.10.0, Spring Modulith 2.2.0)

ผล `mvn -o test`: **77 tests ผ่านทั้งหมด** (`BUILD SUCCESS`) และลบ `target/` ออกแล้ว

## สรุปสั้น ๆ

- มี **endpoint เดียว** สำหรับ workflow คือ `POST /api/onboarding-applications/{id}/actions` ระบบดูฟิลด์ `action` ใน body แล้ว map ไปเป็น type ของ request นั้นเลย (Jackson `@JsonTypeInfo` + `sealed interface`) แต่ละ action จึงตรวจ validation เฉพาะฟิลด์ของตัวเอง
- กฎเรื่อง state (ลำดับ step, submit ได้เมื่อข้อมูลครบ, withdraw ได้ก่อน submit, reject ได้หลัง submit) อยู่ใน entity `OnboardingApplication` ที่เดียว
- เวลา **SUBMIT** หรือ **REJECT** ระบบไม่เรียก Camunda ใน request ตรง ๆ แต่ publish domain event ไว้ใน transaction เดียวกับการเปลี่ยน state ผ่าน **Spring Modulith Event Publication Registry** (transactional outbox) หลัง commit แล้วจึงส่ง message ไป Camunda แบบ async
- ถ้า Camunda ล่ม request ของร้านค้ายังได้ 200 และ event จะค้างเป็น incomplete รอ retry

## Endpoints

| Method | Path | Role | หมายเหตุ |
|---|---|---|---|
| `POST` | `/api/onboarding-applications` | MERCHANT | เปิดคำขอใหม่ ได้ `201` + `Location` และ status = `DRAFT` |
| `GET` | `/api/onboarding-applications/{id}` | MERCHANT (เจ้าของ) / REVIEWER | response มี `allowedActions` ไว้ให้ UI ใช้ |
| `POST` | `/api/onboarding-applications/{id}/actions` | ตาม action | endpoint เดียวสำหรับทุก action |

### Action ใน body

| `action` | Role | ฟิลด์ / validation | State |
|---|---|---|---|
| `BUSINESS_INFO` | MERCHANT | `businessName` (not blank, ≤200), `registrationNumber` (`\d{13}`) | DRAFT |
| `BANK_ACCOUNT` | MERCHANT | `bankCode` (`\d{3}`), `accountNumber` (`\d{10,12}`) | DRAFT, ต้องทำ BUSINESS_INFO ก่อน |
| `KYC_DOCUMENTS` | MERCHANT | `documentIds` อย่างน้อย 1 รายการ, ไม่ blank (ระบบตัดตัวซ้ำออกให้) | DRAFT, ต้องทำ BANK_ACCOUNT ก่อน |
| `SUBMIT` | MERCHANT | `termsAccepted` ต้องเป็น `true` | DRAFT และ 3 step ครบ → `SUBMITTED` → **แจ้ง Camunda** |
| `WITHDRAW` | MERCHANT | – | DRAFT เท่านั้น → `WITHDRAWN` (terminal) |
| `REJECT` | REVIEWER | `reason` (not blank, ≤1000) | SUBMITTED เท่านั้น → `REJECTED` (terminal) → **แจ้ง Camunda** |

ตัวอย่าง:

```json
POST /api/onboarding-applications/{id}/actions
{"action":"BUSINESS_INFO","businessName":"Shop A","registrationNumber":"0105551234567"}

{"action":"BANK_ACCOUNT","bankCode":"014","accountNumber":"1234567890"}
{"action":"KYC_DOCUMENTS","documentIds":["doc-1","doc-2"]}
{"action":"SUBMIT","termsAccepted":true}
{"action":"WITHDRAW"}
{"action":"REJECT","reason":"Registration number does not match documents"}
```

ร้านค้าแก้ step ก่อนหน้าได้ตลอดตอนยังเป็น DRAFT (ส่ง action เดิมซ้ำ) ใน response เลขบัญชีจะถูก mask เหลือ 4 หลักท้าย (`******7890`)

### Error mapping (RFC 9457 `ProblemDetail` มีฟิลด์ `code`)

| HTTP | กรณี |
|---|---|
| `400` | validation ไม่ผ่าน, ไม่มี `action`, `action` ที่ระบบไม่รู้จัก, JSON เสีย |
| `401` | ไม่ได้ login |
| `403` `ACTION_FORBIDDEN` | role ไม่ตรงกับ action (เช่น REVIEWER ส่ง BUSINESS_INFO หรือ MERCHANT ส่ง REJECT) |
| `404` `APPLICATION_NOT_FOUND` | ไม่มีคำขอนี้ หรือเป็นคำขอของร้านอื่น (ตอบ 404 เพื่อไม่ให้รู้ว่าคำขอนั้นมีอยู่) |
| `409` `STEP_OUT_OF_ORDER` / `APPLICATION_INCOMPLETE` / `INVALID_STATE` | ทำ action ผิด state หรือผิดลำดับ |
| `409` `CONCURRENT_UPDATE` | มี 2 request แก้คำขอเดียวกันพร้อมกัน (`@Version` optimistic lock) |

## การแจ้ง Camunda 8

```
HTTP SUBMIT/REJECT
  └─ @Transactional: เปลี่ยน state + บันทึก event ลงตาราง event_publication (commit พร้อมกัน)
        └─ after commit, @Async (@ApplicationModuleListener) → WorkflowNotifier
              └─ CamundaWorkflowGateway.publishMessage(...)
```

| Event | Camunda message | correlationKey | messageId | Variables |
|---|---|---|---|---|
| SUBMIT | `merchant-onboarding-submitted` (message start event) | `applicationId` | `submitted-{id}` | `applicationId`, `merchantId`, `submittedAt` |
| REJECT | `merchant-onboarding-rejected` (boundary event บน user task "Review application") | `applicationId` | `rejected-{id}` | `rejectedBy`, `rejectReason`, `rejectedAt` |

เหตุผลของ design นี้:

- **ไม่เรียก Camunda ใน transaction ของ request** ถ้าเรียกตรง ๆ จะเจอ 2 ปัญหา ปัญหาแรกคือ Camunda รับ message แล้วแต่ DB rollback ปัญหาที่สองคือ DB commit แล้วแต่ Camunda ไม่ได้รับ message การใช้ outbox ทำให้ส่ง message ก็ต่อเมื่อ state ถูกบันทึกแล้วจริงเท่านั้น
- **Idempotent** การส่งแบบ outbox เป็นแบบ at-least-once จึงตั้ง `messageId` ให้คงที่ต่อคำขอ ถ้าส่งซ้ำ Camunda จะตอบ duplicate (REST 409 / gRPC `ALREADY_EXISTS`) แล้ว gateway ถือว่าส่งสำเร็จ นอกจากนี้ message start event ที่มี correlationKey เดียวกันยังกันไม่ให้เกิด process instance ซ้อนกันด้วย
- **ส่งแค่ id และข้อมูลจำเป็นเข้า process variables** ข้อมูลธนาคารและข้อมูลบริษัทเก็บไว้ที่ service นี้ ถ้า process ต้องใช้ให้มาเรียก API เอา
- ถ้าเรียก Camunda ไม่สำเร็จ event จะค้างเป็น incomplete ใน config ตั้ง `spring.modulith.events.republish-outstanding-events-on-restart: true` ไว้แล้ว จึง retry ตอน restart ส่วนใน production ควรมี scheduled job เรียก `IncompleteEventPublications.resubmitIncompletePublicationsOlderThan(...)` เพิ่มด้วย
- BPMN อยู่ที่ `src/main/resources/bpmn/merchant-onboarding.bpmn` และ deploy ผ่าน `@Deployment` (`CamundaDeploymentConfig`) เฉพาะตอน `camunda.client.enabled=true`

## โครงสร้าง project

```
project/
├── pom.xml
└── src
    ├── main/java/com/example/onboarding
    │   ├── MerchantOnboardingApplication.java   (@EnableAsync, Clock bean)
    │   ├── domain/   OnboardingApplication (entity + state machine), ActionType, Role, events, exceptions, repository
    │   ├── api/      OnboardingController, ActionRequest (sealed + Jackson polymorphism), OnboardingService,
    │   │             ApplicationResponse, Actor, ApiExceptionHandler
    │   ├── workflow/ WorkflowGateway (port), CamundaWorkflowGateway, WorkflowNotifier (@ApplicationModuleListener),
    │   │             CamundaWorkflowProperties, CamundaDeploymentConfig
    │   └── security/ SecurityConfig (stateless, HTTP Basic), LocalUsersConfig (profile local)
    ├── main/resources/application.yml, bpmn/merchant-onboarding.bpmn
    └── test/...  + application-test.yml (H2, camunda.client.enabled=false)
```

## Tests (77 tests ผ่าน)

| Test class | ประเภท | ครอบคลุม |
|---|---|---|
| `OnboardingApplicationTest` | Unit (plain JUnit) | state machine ทุก transition, ลำดับ step, submit ตอนข้อมูลยังไม่ครบ/ไม่ยอมรับ terms, terminal states, `allowedActions` |
| `OnboardingApiIntegrationTest` | `@SpringBootTest` + MockMvc + H2 | flow เต็ม (submit → reject) ที่ verify ว่าแจ้ง Camunda ครบ, withdraw แล้วไม่แจ้ง, validation 400 (เลขทะเบียน 12/14 หลัก, เลขบัญชี 9/13 หลัก, docs ว่าง, terms=false, reject ไม่มีเหตุผล, action ที่ไม่รู้จัก), 401/403/404 (role ผิด, ร้านอื่น), 409 (ผิดลำดับ, submit ซ้ำแล้วแจ้ง Camunda ครั้งเดียว, withdraw หลัง submit) |
| `WorkflowOutboxIntegrationTest` | `@SpringBootTest` + H2 | ตอน Camunda ล่ม SUBMIT ยังสำเร็จและ event ค้างเป็น incomplete จากนั้น resubmit แล้ว event เปลี่ยนเป็น completed |
| `CamundaWorkflowGatewayTest` | Unit (mock `CamundaClient`) | message name, correlationKey, messageId, TTL, variables, กรณี duplicate (REST 409 / gRPC) ถือว่าสำเร็จ, error อื่นถูก throw ต่อเพื่อให้ retry |
| `OptimisticLockingTest` | `@DataJpaTest` | update ที่ใช้ version เก่าถูกปฏิเสธ |
| `WorkflowNotifierTest`, `ApplicationResponseTest`, `ApiExceptionHandlerTest` | Unit | ส่ง event ต่อให้ gateway, mask เลขบัญชี, map 409 |

รัน test:

```bash
cd outputs/project
mvn -o test
```

## วิธีรันจริง (ต้องมี Camunda 8)

```bash
# Camunda 8 Run / docker compose: REST 8080, gRPC 26500 (app นี้ใช้ port 8081)
mvn -o spring-boot:run -Dspring-boot.run.profiles=local
curl -u merchant-a:changeit -X POST localhost:8081/api/onboarding-applications
```

Profile `local` สร้าง demo users ให้ 3 คนคือ `merchant-a`, `merchant-b` และ `reviewer-1` (password มาจาก `onboarding.local-users.password` ค่า default คือ `changeit`) ใช้บนเครื่อง dev เท่านั้น

## ข้อสมมติและสิ่งที่ควรทำต่อก่อนขึ้น production

1. **รหัสธนาคาร** สมมติว่าเป็นเลข 3 หลักตามรหัสธนาคารไทย (เช่น `002`, `004`, `014`) ถ้าใช้ format อื่นให้แก้ `@Pattern` ใน `ActionRequest.BankAccount`
2. **เลขทะเบียนนิติบุคคล** ตอนนี้ตรวจแค่ว่าเป็นตัวเลข 13 หลักตาม requirement เลขทะเบียนจริงมี check digit (mod 11 แบบเดียวกับเลขบัตรประชาชน) เพิ่ม custom validator ได้ถ้าต้องการ
3. **Authentication** ตอนนี้เป็น HTTP Basic สำหรับ demo ของจริงควรเปลี่ยนเป็น `oauth2ResourceServer().jwt()` แล้ว map claim เป็น `ROLE_MERCHANT` / `ROLE_REVIEWER` และควรผูก `merchantId` กับ claim ของร้านค้า ไม่ใช่ใช้ username
4. **DB schema** ตอนนี้ใช้ `ddl-auto: update` บน H2 ของจริงควรใช้ Flyway/Liquibase (รวมตาราง `event_publication` ของ Modulith) กับ PostgreSQL
5. **Retry ของ outbox** ควรเพิ่ม scheduled job สำหรับ resubmit incomplete publications และลบ completed publications เก่า (`CompletedEventPublications.deletePublicationsOlderThan`)
6. **Approve flow** requirement ไม่ได้ระบุไว้ ใน BPMN ตอนนี้ user task "Review application" จบที่ Approved เมื่อ complete ใน Tasklist แต่ status ของ service นี้ยังไม่มี `APPROVED` ถ้าต้องการต้องเพิ่ม job worker หรือ action `APPROVE`
7. **Idempotency ฝั่ง client** ถ้า client retry SUBMIT ระบบจะตอบ 409 (`INVALID_STATE`) ซึ่งปลอดภัยแล้ว ถ้าต้องการให้ retry ได้ 200 เหมือนเดิมให้เพิ่ม `Idempotency-Key` header
8. ยังไม่ได้ทดสอบกับ Camunda engine จริง เพราะเครื่อง offline ส่วนที่คุยกับ Camunda ทดสอบด้วย mock `CamundaClient` ส่วน `camunda-process-test-spring` ใน `~/.m2` เป็นเวอร์ชัน 8.8.3 ซึ่งไม่ตรงกับ 8.10.0 ถ้า online แล้วควรเพิ่ม process test ด้วย `camunda-process-test-spring` 8.10.0 เพื่อ verify ว่า BPMN และ message correlation ทำงานจริง
