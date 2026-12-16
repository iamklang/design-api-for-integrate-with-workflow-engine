# Claim API (Spring Boot 4.1.3, Java 21, ยังไม่มี workflow engine)

ทำเป็น Maven project ใหม่ที่ `outputs/project/` แล้ว `mvn -o test` ผ่าน **36 tests, 0 failures** ส่วน `check_invariants.py` ได้ **0 FAIL, 0 WARN, 16 PASS**

## ทำไมเลือก action endpoint เดียว

ผมใช้ `POST /claims/{id}/actions` แบบ body `{"action": ..., "data": {...}}` เพราะ requirement บอกว่า client ต้องรู้ว่าตอนนี้ทำ action อะไรได้บ้าง และ action ที่ทำได้ขึ้นกับทั้ง status และ role (claimant หรือ adjuster) client จึงอ่าน `allowedActions` แล้วส่งชื่อ action กลับมาได้เลย

ข้อควรรู้: ถ้าองค์กรใช้ Zalando RESTful API Guidelines ข้อ #138 ("avoid actions") จะห้ามแบบนี้ ทางเลือกคือแยก endpoint ต่อ action เช่น `POST /claims/{id}/approval` ซึ่งเหมาะกับ external client ที่ gen code จาก OpenAPI

## 1. Workflow spec ที่ implement

| action | ทำได้จาก status | status ถัดไป | role | `data` + constraints |
|---|---|---|---|---|
| `SUBMIT_CLAIM` | DRAFT, SUBMITTED | SUBMITTED | CLAIMANT | `policyNumber` (@NotBlank, ≤50), `incidentDate` (@NotNull @Past), `amount` (@NotNull @Positive, 12+2 digits) |
| `ADD_EVIDENCE` | DRAFT, SUBMITTED | status เดิม | CLAIMANT | `fileIds` (@NotEmpty, ≤20 รายการ, แต่ละตัว @NotBlank ≤100) ต่อท้ายรายการเดิม ถ้า id ซ้ำจะไม่ถูกเพิ่มอีก |
| `START_REVIEW` | SUBMITTED | UNDER_REVIEW | ADJUSTER | ไม่มี field (ส่ง `{}` หรือไม่ส่ง `data` ก็ได้ ถ้ามี field จะได้ 400) บันทึก `reviewerId` |
| `APPROVE` | UNDER_REVIEW | APPROVED | ADJUSTER | `approvedAmount` (@NotNull @Positive) และ **ต้องไม่เกิน `amount`** ซึ่ง domain เป็นคนเช็ก |
| `REJECT` | UNDER_REVIEW | REJECTED | ADJUSTER | `reason` (@NotBlank, ≤1000) |

สิ่งที่ผมสมมติเอง (แก้ได้):
- `SUBMIT_CLAIM` ซ้ำตอน SUBMITTED ได้ เพื่อให้ claimant แก้ข้อมูลก่อนเริ่ม review ได้ (ตรงกับที่โจทย์บอกว่าทำได้ตอน DRAFT หรือ SUBMITTED)
- APPROVED และ REJECTED เป็น terminal status คือไม่มี action ต่อ
- claimant เห็นเฉพาะ claim ของตัวเอง ถ้าเป็นของคนอื่นจะได้ **404 ไม่ใช่ 403** เพื่อไม่ให้รู้ว่ามี id นั้นอยู่ ส่วน adjuster เห็นทุก claim รวมถึง DRAFT ด้วย ถ้าไม่อยากให้ adjuster เห็น DRAFT ต้องเพิ่ม filter ใน `loadVisible`
- `@Past` นับจากวันที่ของ JVM timezone ดังนั้น "วันนี้" ไม่นับเป็นอดีต ถ้าต้องการให้วันนี้ผ่านให้ใช้ `@PastOrPresent`
- `approvedAmount > amount` คืน **400 `invalid-payload` ที่ pointer `/data/approvedAmount`** เพราะ client จะได้แสดง error ใต้ field นั้นแบบเดียวกับ validation error อื่น

`allowedActions` แยกตาม role แบบนี้ (มี test ยืนยัน):

| status | claimant | adjuster |
|---|---|---|
| DRAFT | SUBMIT_CLAIM, ADD_EVIDENCE | – |
| SUBMITTED | SUBMIT_CLAIM, ADD_EVIDENCE | START_REVIEW |
| UNDER_REVIEW | – | APPROVE, REJECT |
| APPROVED / REJECTED | – | – |

ทั้งการบังคับ transition และ `allowedActions` อ่านจากตารางเดียวกันคือ enum `ActionType` ดังนั้น API จะไม่โชว์ action ที่ domain จะปฏิเสธ

## 2. Endpoint contract

| Method | Path | Headers ที่ต้องส่ง | Success |
|---|---|---|---|
| POST | `/claims` (CLAIMANT) | – | 201 + `Location` + `ETag: "0"` สร้าง claim ใน status DRAFT |
| GET | `/claims/{id}` | – | 200 + `ETag` + `allowedActions` ตาม role ของผู้เรียก |
| POST | `/claims/{id}/actions` | `If-Match`, `Idempotency-Key` | 200 + `ETag` ใหม่ (ถ้าเป็น replay จะมี `Idempotent-Replayed: true`) |

ตัวอย่าง request และ response (ค่าจริงจาก test):

```http
POST /claims/595d…/actions
If-Match: "3"
Idempotency-Key: 7f9c2e1a-approve
Content-Type: application/json

{"action":"APPROVE","data":{"approvedAmount":8000}}

HTTP/1.1 200
ETag: "4"
{"id":"595d…","status":"APPROVED","version":4,"policyNumber":"POL-123","incidentDate":"2026-01-10",
 "amount":10000.00,"evidenceFileIds":["file-1","file-2"],"reviewerId":"adam","approvedAmount":8000.00,
 "decidedBy":"adam", …, "allowedActions":[]}
```

### กัน double submit จาก mobile ที่ retry

- ทุก action ต้องส่ง `Idempotency-Key` ซึ่ง mobile ต้อง gen ครั้งเดียวต่อการกดหนึ่งครั้ง แล้วใช้ key เดิมทุกครั้งที่ retry
- key ถูก scope ด้วย actor + claim id ทำให้สอง user ที่บังเอิญใช้ key เดียวกันจะไม่ชนกัน
- request ที่ส่งซ้ำด้วย key และ body เดิม (ลำดับ field ต่างกันได้ เพราะ hash body หลัง sort key แล้ว) จะได้ **response เดิม** พร้อม `Idempotent-Replayed: true` และ state ไม่เปลี่ยนซ้ำ
- ถ้าใช้ key เดิมแต่ body ต่างกันจะได้ **422 `idempotency-key-reused`**
- ถ้าสอง request ที่เหมือนกันมาถึงพร้อมกัน (double-tap) จะมีตัวเดียวที่ทำสำเร็จ อีกตัวจะชน `@Version` ตอน flush แล้วได้ 412 client แค่ retry ด้วย key เดิมก็จะได้ replay (ทดสอบด้วย thread จริง 5 รอบ ผลเป็น `[ok, ObjectOptimisticLockingFailureException]` ทุกรอบ และ version เป็น 1)
- response กับ idempotency record ถูกบันทึกใน transaction เดียวกับการเปลี่ยน state จึง commit หรือ rollback ไปพร้อมกัน

### กัน lost update ตอนสอง adjuster แก้พร้อมกัน

- `ETag` คือค่า JPA `@Version` ทุก action ต้องส่ง `If-Match` มาด้วย
  - ถ้าไม่ส่งจะได้ **428**
  - ถ้า version ไม่ตรงจะได้ **412** พร้อม `ETag` ปัจจุบัน
  - เทียบแบบ strong comparison คือ `W/"…"` จะไม่ match เสมอ
- ถ้าสองคนผ่านการเช็ก `If-Match` พร้อมกัน การ `saveAndFlush` จะรัน `UPDATE … WHERE version = ?` ทำให้คนที่แพ้ได้ `OptimisticLockingFailureException` ซึ่งถูก map เป็น 412
- test มีสองแบบ:
  - adam APPROVE แล้ว beth REJECT ด้วย ETag เดิมทีหลัง: beth ได้ 412 พร้อม `ETag: "3"` และ status ยังเป็น APPROVED ที่ adam ตัดสิน
  - แข่งกันด้วย thread จริง: มีคนชนะคนเดียวทุกรอบ

### Error catalogue (`application/problem+json`, RFC 9457)

| Status | `type` (base `https://api.example.com/problems/`) | เกิดเมื่อ |
|---|---|---|
| 400 | `unknown-action` | ชื่อ action ไม่รู้จัก (response มี `supportedActions`) |
| 400 | `invalid-payload` | envelope ผิด, `data` ผิด type, มี field ที่ไม่รู้จัก, Bean Validation ไม่ผ่าน, `approvedAmount` เกิน `amount`, ไม่ส่ง `Idempotency-Key` หรือ format ผิด (`errors[]` มี `pointer` เช่น `/data/incidentDate` หรือ `header`) |
| 403 | `forbidden-action` | role ทำ action นี้ไม่ได้ เช่น claimant ส่ง APPROVE หรือ adjuster ส่ง SUBMIT_CLAIM |
| 404 | `not-found` | ไม่มี claim นี้ หรือเป็น claim ของ claimant คนอื่น |
| 409 | `action-not-allowed` | status ปัจจุบันไม่อนุญาต action นี้ (response มี `action` และ `currentStatus`) |
| 409 | `concurrent-request` | safety net กรณี primary key ของ idempotency record ชนกัน |
| 412 | `stale-version` | `If-Match` ไม่ตรง หรือแพ้ race ตอน flush |
| 422 | `idempotency-key-reused` | ใช้ key เดิมแต่ body ต่างกัน |
| 428 | `precondition-required` | ไม่ส่ง `If-Match` |

ลำดับการทำงานของ pipeline ใน `ClaimService.execute()`:
1. resolve action
2. เช็ก role
3. bind และ validate `data` แบบ strict
4. idempotency replay
5. load claim และเช็ก visibility
6. เช็ก `If-Match`
7. domain transition
8. `saveAndFlush`
9. publish event
10. เก็บ response สำหรับ idempotency

## 3. ไฟล์ที่สร้าง (`outputs/project/`)

- `pom.xml` ใช้ Boot 4.1.3 parent, Java 21, starters webmvc/validation/data-jpa/security, h2 และ test deps ไม่มี Camunda และ Spring Modulith
- `src/main/resources/application.yaml`
- `src/main/java/com/example/claim/`
  - `domain/`: `Claim` (aggregate, `@Version`, mutator หนึ่งตัวต่อ action), `ClaimStatus`, `ActionType` (ตาราง transition), `ActionNotAllowedException`, `ClaimRuleViolationException`, `ClaimRepository`, events `ClaimOpened` และ `ClaimActionAccepted`
  - `application/`: `ClaimService` (pipeline), `ActionHandlerRegistry` (ถ้า handler ขาดหรือซ้ำจะ fail ตอน startup), `ActionPayloadReader` (strict JsonMapper copy), `RequestFingerprint`, `IdempotencyStore`/`IdempotencyRecord`, `VersionPrecondition`, `ClaimView`/`ClaimViewAssembler`, `Actor`, `Roles`, exceptions
  - `application/command/`: `ActionData` (sealed), `SubmitClaimData`, `AddEvidenceData`, `StartReviewData`, `ApproveData`, `RejectData`
  - `application/handler/`: handler หนึ่งตัวต่อ action
  - `api/`: `ClaimController`, `ActionRequest`, `ApiExceptionHandler`, `ProblemTypes`, `PreconditionRequiredException`
  - `config/`: `SecurityConfig` (HTTP Basic สำหรับ demo, permit ERROR dispatch), `ClockConfig`
- `src/test/java/com/example/claim/`
  - `domain/ClaimTest` (7 tests)
  - `application/ActionPayloadReaderTest` (9)
  - `application/RequestFingerprintTest` (2)
  - `application/ActionHandlerRegistryTest` (2)
  - `application/ConcurrencyTest` (3: double-tap ด้วย key เดิม, สอง adjuster แข่งกัน, lost race ตอน flush)
  - `api/ClaimActionApiTest` (13: MockMvc ครอบคลุม 200/400/403/404/409/412/422/428, `allowedActions` ตาม status และ role, replay, events)

## 4. ผลการรัน

```
mvn -o test   ->  Tests run: 36, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS
python3 skills/springboot-workflow-action-api/scripts/check_invariants.py outputs/project
              ->  0 FAIL, 0 WARN, 16 PASS
```

ตอนรันรอบแรก script ขึ้น FAIL "class-level @Validated" ซึ่งเป็น false positive เพราะไปเจอคำว่า `@Validated` ใน comment ของ controller ผมแก้ comment แล้วรันใหม่ได้ผ่านหมด

ลบ `target/` ออกแล้ว

## 5. สิ่งที่ยังไม่ได้ verify หรือต้องทำต่อ

- **ยังไม่มี workflow engine.** domain event (`ClaimOpened`, `ClaimActionAccepted`) ถูก publish ใน transaction แล้วแต่ยังไม่มี listener ถ้าจะต่อ Camunda หรือส่ง notification ให้เพิ่ม `spring-modulith-starter-jpa` แล้วใช้ `@ApplicationModuleListener` เป็น outbox ห้ามเรียก engine ใน `@Transactional`
- **Retention.** ยังไม่มี job ลบ `idempotency_record` ที่เก่า (draft IETF ให้ server กำหนดเอง เช่น 24 ชม.) ควรบอก mobile team ว่า key มีอายุเท่าไร
- **Schema.** ใช้ H2 กับ `ddl-auto` สำหรับ demo ถ้าขึ้น production ให้ใช้ Flyway หรือ Liquibase สร้าง `claim`, `claim_evidence` และ `idempotency_record`
- **Security.** ใช้ HTTP Basic สำหรับ demo ถ้าขึ้นจริงให้เปลี่ยนเป็น `oauth2ResourceServer(jwt)` แล้ว map claim ใน JWT เป็น `ROLE_CLAIMANT` และ `ROLE_ADJUSTER`
- **Concurrency.** test แข่งกันด้วย thread จริงบน H2 เท่านั้น ยังไม่ได้ลองบน Postgres ซึ่ง lock behaviour อาจต่างกัน แต่ผลที่ client เห็น (412) ควรเหมือนเดิมเพราะใช้ `@Version`
- **fileIds.** ยังไม่เช็กว่ามีไฟล์นั้นอยู่จริงใน file service และยังไม่มี list/search endpoint สำหรับ adjuster
- **Jackson binding.** Jackson จะหยุดที่ binding error ตัวแรก ถ้า field หนึ่งผิด type เช่น `incidentDate` เป็น `"yesterday"` จะเห็น error ของ field นั้นก่อน ส่วน validation error ของ field อื่นจะโผล่ในรอบถัดไป
