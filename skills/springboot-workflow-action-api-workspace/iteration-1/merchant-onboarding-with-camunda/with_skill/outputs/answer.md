# Merchant onboarding API (Option B: endpoint เดียวรับ action) + Camunda 8

สร้าง project ใหม่ไว้ที่ `outputs/project/` (Spring Boot 4.1.3, Java 21, Maven, H2) แล้ว `mvn -o test` ผ่านครบ **53 tests, 0 failures** (รัน 2 รอบ ผ่านทั้งสองรอบ) และ `check_invariants.py` ได้ **18 PASS, 0 WARN, 0 FAIL**

> **ข้อควรรู้ก่อนเลือกแบบนี้:** แบบ "endpoint เดียว + action ใน body" เหมาะเมื่อ client ถาม `allowedActions` แล้วส่งชื่อ action กลับมา และ action ที่ทำได้เปลี่ยนตาม status/role (กรณีนี้ใช่: MERCHANT กับ REVIEWER เห็นปุ่มไม่เหมือนกัน) แต่ถ้า client ภายนอกอยากได้ typed endpoint ต่อ step จาก OpenAPI codegen ให้ใช้ per-step endpoint แทน (เช่น `PUT /merchant-onboardings/{id}/bank-account`) และถ้าองค์กรใช้ Zalando guidelines ข้อ #138 ("avoid actions") ห้ามแบบนี้ไว้

## 1. Workflow spec ที่ implement

| action | ทำได้จาก status | status ถัดไป | role | `data` + validation | แจ้ง Camunda? |
|---|---|---|---|---|---|
| `SUBMIT_BUSINESS_INFO` | DRAFT, BUSINESS_INFO_SUBMITTED | BUSINESS_INFO_SUBMITTED | MERCHANT | `shopName` (NotBlank, ≤200), `registrationNumber` (`\d{13}`) | ไม่ |
| `SUBMIT_BANK_ACCOUNT` | BUSINESS_INFO_SUBMITTED, BANK_ACCOUNT_SUBMITTED | BANK_ACCOUNT_SUBMITTED | MERCHANT | `bankCode` (`\d{3}`), `accountNumber` (`\d{10,12}`) | ไม่ |
| `SUBMIT_KYC_DOCUMENTS` | BANK_ACCOUNT_SUBMITTED, KYC_DOCUMENTS_SUBMITTED | KYC_DOCUMENTS_SUBMITTED | MERCHANT | `documentIds` (อย่างน้อย 1, ≤20, แต่ละตัว NotBlank) | ไม่ |
| `SUBMIT` | KYC_DOCUMENTS_SUBMITTED | SUBMITTED | MERCHANT | `termsAccepted` (NotNull + AssertTrue) | **ใช่: start process** |
| `WITHDRAW` | DRAFT ถึง KYC_DOCUMENTS_SUBMITTED (ก่อน submit) | WITHDRAWN (terminal) | MERCHANT | `reason` (optional, ≤500) | ไม่ |
| `REJECT` | SUBMITTED | REJECTED (terminal) | REVIEWER | `reason` (NotBlank, ≤1000) | **ใช่: publish message** |

Assumptions ที่ตั้งเอง (แก้ได้ง่าย):
- **ส่ง step เดิมซ้ำได้** เพื่อแก้ข้อมูล (`from` รวม status ของ step ตัวเอง) แต่ข้าม step ไม่ได้ (409)
- **`bankCode` = รหัสธนาคารไทย 3 หลัก** (เช่น 002, 004, 014) ถ้าใช้ SWIFT/ชื่อย่อให้แก้ `@Pattern` ใน `BankAccountData`
- **Camunda process เริ่มตอน `SUBMIT` ไม่ใช่ตอนเปิดคำขอ** เพราะคุณบอกว่าแจ้ง Camunda แค่ SUBMIT กับ REJECT และ WITHDRAW เกิดก่อน submit เสมอ จึงไม่มี process instance ค้างจากคำขอที่ถูก withdraw
- **ข้อมูล draft ไม่ไป Camunda** ส่งไปแค่ตัวแปรที่ process ใช้ route: SUBMIT ส่ง `onboardingId, merchantId, kycDocumentCount` ส่วน REJECT ส่ง `rejectedBy, rejectReason` ส่วนเลขบัญชีกับเอกสารเก็บใน API DB เท่านั้น
- **Visibility:** MERCHANT เห็นเฉพาะคำขอของตัวเอง (ของคนอื่นได้ **404** ไม่ใช่ 403 เพื่อไม่ให้รู้ว่า id มีอยู่) ส่วน REVIEWER เห็นทุกคำขอ และเปิดคำขอใหม่ไม่ได้ (403)
- **ยังไม่มี APPROVE** เพราะไม่ได้ขอ (ดูข้อ 5)
- Response แสดง `accountNumberMasked` (เช่น `******7890`) แทนเลขบัญชีเต็ม

## 2. Endpoint contract

| Method | Path | ใช้ทำอะไร | Header ที่ต้องส่ง | Success |
|---|---|---|---|---|
| POST | `/merchant-onboardings` | MERCHANT เปิดคำขอ (DRAFT) | – | 201 + `Location` + `ETag: "0"` |
| GET | `/merchant-onboardings/{id}` | ดู status, ข้อมูล, `allowedActions` ของผู้เรียกคนนั้น | – | 200 + `ETag` |
| POST | `/merchant-onboardings/{id}/actions` | ทำ action (endpoint เดียว) | `If-Match`, `Idempotency-Key` | 200 + `ETag` ใหม่ (replay จะได้ `Idempotent-Replayed: true` เพิ่ม) |

ตัวอย่าง request:

```http
POST /merchant-onboardings/{id}/actions
If-Match: "1"
Idempotency-Key: 7f6c1c2e-bank-0001
Content-Type: application/json

{"action":"SUBMIT_BANK_ACCOUNT","data":{"bankCode":"004","accountNumber":"1234567890"}}
```

```json
HTTP/1.1 200
ETag: "2"

{"id":"…","status":"BANK_ACCOUNT_SUBMITTED","version":2,"merchantId":"somchai",
 "businessInfo":{"shopName":"Khao Man Gai","registrationNumber":"0105556000001"},
 "bankAccount":{"bankCode":"004","accountNumberMasked":"******7890"},
 "kycDocumentIds":[],"submittedAt":null,"rejection":null,
 "allowedActions":[{"action":"SUBMIT_BANK_ACCOUNT","method":"POST","href":"/merchant-onboardings/…/actions"},
                   {"action":"SUBMIT_KYC_DOCUMENTS","method":"POST","href":"/merchant-onboardings/…/actions"},
                   {"action":"WITHDRAW","method":"POST","href":"/merchant-onboardings/…/actions"}]}
```

ตัวอย่าง action อื่น:
- `{"action":"SUBMIT","data":{"termsAccepted":true}}`
- `{"action":"REJECT","data":{"reason":"registration number not found"}}` (REVIEWER)

`allowedActions` = action ที่ทำได้จาก status ปัจจุบัน ∩ action ที่ role ของผู้เรียกทำได้ ตัวอย่างเช่น ตอน DRAFT merchant จะเห็น `[SUBMIT_BUSINESS_INFO, WITHDRAW]` ส่วน reviewer เห็น `[]` และหลัง SUBMIT merchant จะเห็น `[]` ส่วน reviewer เห็น `[REJECT]`

### Error catalogue (RFC 9457 `application/problem+json`, `type` = `https://api.example.com/problems/…`)

| Status | type | เกิดเมื่อ | extension |
|---|---|---|---|
| 400 | `unknown-action` | `action` ไม่อยู่ใน catalogue | `supportedActions` |
| 400 | `invalid-payload` | ไม่มี `action`, `data` ผิด type, field ที่เป็นของ action อื่น (strict binding), Bean Validation ไม่ผ่าน, ไม่มี `Idempotency-Key` หรือรูปแบบผิด | `errors[]` ที่มี `pointer` (เช่น `/data/registrationNumber`, `/data/documentIds/1`, `/action`) หรือ `header` |
| 401 | – | ไม่ได้ authenticate | – |
| 403 | `forbidden-action` | role ทำ action นี้ไม่ได้ (เช่น merchant REJECT หรือ reviewer WITHDRAW) ซึ่งเช็กก่อน validate body | – |
| 404 | `not-found` | ไม่มี id นี้ หรือเป็นคำขอของ merchant คนอื่น | – |
| 409 | `action-not-allowed` | status ปัจจุบันไม่อนุญาต (ข้าม step, WITHDRAW หลัง SUBMIT, REJECT ก่อน SUBMIT) | `action`, `currentStatus` |
| 409 | `concurrent-request` | safety net กรณี PK ของ idempotency record ชนกัน | – |
| 412 | `stale-version` | `If-Match` ไม่ตรง (ใช้ strong comparison ดังนั้น `W/"1"` ไม่ match) หรือแพ้ race ตอน flush | header `ETag` ปัจจุบัน |
| 422 | `idempotency-key-reused` | key เดิมแต่ body ต่าง (ใช้ fingerprint ของทั้ง `action` + `data` และไม่สนลำดับ key) | – |
| 428 | `precondition-required` | ไม่ส่ง `If-Match` | – |

## 3. Design ภายใน (ย่อ)

Pipeline ใน `MerchantOnboardingService.execute()` เรียงตามนี้ใน transaction เดียว:
1. resolve action
2. เช็ก role (403)
3. bind `data` ด้วย strict mapper + Bean Validation (400)
4. idempotency replay/422
5. load + visibility (404)
6. `If-Match` (412)
7. transition ใน domain (409)
8. `saveAndFlush`
9. publish `ActionAccepted` ลง Spring Modulith outbox
10. เก็บ response ไว้ replay

**การแจ้ง Camunda ไม่อยู่ใน transaction:** `WorkflowEventRelay` (`@ApplicationModuleListener`) ทำงาน async หลัง commit แล้วเรียก `WorkflowPort`
- **SUBMIT:** `newCreateInstanceCommand().bpmnProcessId("merchant-onboarding").latestVersion().businessId(onboardingId)` ถ้าได้ `ALREADY_EXISTS` (gRPC) หรือ 409 (REST) ให้ถือว่าสำเร็จ เพราะ relay เป็น at-least-once
- **REJECT:** `newPublishMessageCommand().messageName("merchant-onboarding-rejected").correlationKey(onboardingId).messageId(eventId).timeToLive(1h)`
- ถ้า Camunda ล่ม publication จะค้างสถานะ incomplete และ `republish-outstanding-events-on-restart=true` หรือ `IncompleteEventPublications.resubmit…` จะส่งซ้ำให้

Transition table มีที่เดียวคือ enum `ActionType(from, target, notifiesWorkflow)` ใช้ทั้งบังคับ transition และสร้าง `allowedActions` ถ้ามี action ไหนไม่มี handler แอปจะ fail ตั้งแต่ startup

**สิ่งที่เจอระหว่างทำ (แก้แล้ว):** ตาราง `event_publication` ของ Spring Modulith JPA ที่ Hibernate generate ให้มี `serialized_event` เป็น `VARCHAR(255)` ทำให้ event SUBMIT/REJECT (ยาว 266-274 ตัวอักษรใน test และ reject reason ยาวได้ถึง 1000) insert ไม่ได้ และ request ล้มเป็น 500 จึงเพิ่ม `src/main/resources/META-INF/orm.xml` ให้ column นี้เป็น long text (CLOB บน H2) **ใน production ที่ใช้ Flyway/Liquibase ให้สร้าง `event_publication` เองโดยใช้ `TEXT`/`CLOB`**

## 4. ไฟล์ที่สร้าง (`outputs/project/`)

- `pom.xml`: Boot 4.1.3 parent, webmvc, validation, data-jpa, security, `spring-modulith-starter-jpa` (BOM 2.2.0), `camunda-spring-boot-starter` 8.10.0, H2, test deps
- `src/main/resources/application.yaml` และ `META-INF/orm.xml`
- `domain/`: `OnboardingStatus`, `ActionType` (transition table), `MerchantOnboarding` (aggregate + `@Version` + mutator ต่อ action), `ActionAccepted`, `ActionNotAllowedException`, `MerchantOnboardingRepository`
- `application/command/`: `ActionData` (sealed), `BusinessInfoData`, `BankAccountData`, `KycDocumentsData`, `SubmitData`, `WithdrawData`, `RejectData`
- `application/handler/`: handler หนึ่งตัวต่อ action (`Submit*Handler`, `SubmitHandler`, `WithdrawHandler`, `RejectHandler`)
- `application/`: `MerchantOnboardingService` (pipeline), `ActionHandlerRegistry`, `ActionPayloadReader`, `RequestFingerprint`, `IdempotencyStore`/`IdempotencyRecord`, `VersionPrecondition`, `MerchantOnboardingView` + assembler, `Actor`, `Roles`, exceptions, `port/WorkflowPort`
- `api/`: `MerchantOnboardingController`, `ActionRequest`, `ApiExceptionHandler`, `ProblemTypes`, `PreconditionRequiredException`
- `adapter/camunda/`: `CamundaWorkflowAdapter` (`@ConditionalOnProperty camunda.client.enabled`), `WorkflowEventRelay`
- `config/`: `SecurityConfig` (HTTP Basic สำหรับ demo, ERROR dispatch permitAll), `ClockConfig`

## 5. ผล test และ check script

`mvn -o test`: **Tests run: 53, Failures: 0, Errors: 0, Skipped: 0**

| Test class | จำนวน | ครอบคลุม |
|---|---|---|
| `domain/MerchantOnboardingTest` | 9 | happy path, ข้าม step, แก้ step เดิม, WITHDRAW ก่อน/หลัง submit, REJECT, มีแค่ SUBMIT/REJECT ที่แจ้ง workflow |
| `application/ActionPayloadReaderTest` | 11 | เลขนิติบุคคล 13 หลัก, เลขบัญชี 10-12 หลัก, bank code, unknown field, type mismatch, list pointer `/data/documentIds/1`, termsAccepted, reject reason, `data` ไม่ใช่ object หรือไม่มี |
| `application/RequestFingerprintTest` | 3 | ลำดับ key ไม่มีผล, value หรือ action เปลี่ยนแล้ว hash เปลี่ยน |
| `application/ActionHandlerRegistryTest` | 3 | fail-fast เมื่อขาด handler หรือมี handler ซ้ำ, `If-Match` strong/weak/list/`*` |
| `api/MerchantOnboardingActionApiTest` (MockMvc) | 20 | flow ครบถึง SUBMIT (Camunda start ด้วย variables ที่ถูกต้อง) และ REJECT (message), `allowedActions` ตาม role, 400/401/403/404/409/412/422/428, replay + reorder, replay ของ SUBMIT ไม่ start process ซ้ำ, WITHDRAW ไม่แตะ Camunda |
| `adapter/camunda/WorkflowOutboxTest` | 2 | listener รันหลัง commit บน thread อื่น, Camunda ล่มแล้ว resubmit สำเร็จ |
| `adapter/camunda/CamundaWorkflowAdapterTest` | 3 | ALREADY_EXISTS (gRPC) และ 409 (REST) นับเป็น duplicate start ส่วน error อื่นไม่นับ |
| `application/OptimisticLockTest` | 1 | แพ้ race แล้วได้ `OptimisticLockingFailureException` (ซึ่ง map เป็น 412) |
| `application/ConcurrencyTest` | 1 | 2 request พร้อมกันด้วย key และ If-Match เดียวกัน ชนะได้ตัวเดียว และ version = 1 |

`python3 skills/springboot-workflow-action-api/scripts/check_invariants.py outputs/project`: **0 FAIL, 0 WARN, 18 PASS**

รันเอง:

```bash
cd outputs/project
mvn -o test
```

## 6. สิ่งที่ยังไม่ได้ verify / ต้องทำต่อ

- **ยังไม่ได้ทดสอบกับ Camunda broker จริง** test ทุกตัวใช้ `camunda.client.enabled=false` แล้ว `@MockitoBean WorkflowPort` ดังนั้นต้องทดสอบเองว่า:
  - deploy BPMN id `merchant-onboarding` ที่มี message catch event `merchant-onboarding-rejected` (correlation key = `onboardingId`)
  - การจับ ALREADY_EXISTS ตอน start ซ้ำ ซึ่ง**ต้องเปิด business-ID uniqueness ที่ cluster ก่อน** (`camunda.process-instance-creation.business-id-uniqueness-enabled` สำหรับ Self-Managed หรือ setting ใน Console สำหรับ SaaS) ไม่อย่างนั้นการ start ซ้ำจะได้ instance ที่สอง
  - ถ้าจะทดสอบระดับ BPMN ให้ใช้ Camunda Process Test หรือ Testcontainers
- **ลำดับ SUBMIT → REJECT:** relay เป็น async ถ้า REJECT เร็วมาก message อาจไปถึงก่อน process instance ถูกสร้าง ซึ่ง TTL 1 ชั่วโมงจะ buffer message ไว้ให้ แต่ควรลองกับ broker จริง
- **APPROVE / ผลจาก Camunda:** ตอนนี้ API ยังไม่รู้ผลอนุมัติ ถ้า process อนุมัติเองต้องเพิ่ม job worker หรือ action `APPROVE` เพื่ออัปเดต status ใน API DB (อย่าอ่าน status จาก Camunda มาคำนวณ `allowedActions` เพราะ query API ของ Camunda เป็น eventually consistent)
- **Security:** ใช้ HTTP Basic สำหรับ demo ใน production ให้เปลี่ยนเป็น `oauth2ResourceServer(jwt)` แล้ว map claim ไปเป็น role `MERCHANT`/`REVIEWER`
- **Schema:** ใช้ Hibernate `ddl-auto` + H2 ถ้าใช้ DB จริงให้ทำ Flyway/Liquibase สำหรับ `merchant_onboarding`, `merchant_onboarding_document`, `idempotency_record`, `event_publication` (ใช้ TEXT ตามที่อธิบายในข้อ 3)
- **Retention:** ยังไม่มี job ลบ `idempotency_record` เก่า และยังไม่ได้ตั้ง `spring.modulith.events.completion-mode` (ค่า default คือ UPDATE) และยังไม่มี scheduled resubmit ของ publication ที่ fail (มีแค่ republish ตอน restart)
- **In-flight request:** request ที่ใช้ key เดียวกันและวิ่งพร้อมกันจะได้ 412 จาก `@Version` (ไม่ใช่ 409 in-flight) ให้ client retry ด้วย key เดิม แล้วจะได้ replay
- Jackson หยุดที่ binding error ตัวแรก (เช่น unknown field) ดังนั้น Bean Validation error ของ field อื่นจะโผล่ในรอบถัดไป
