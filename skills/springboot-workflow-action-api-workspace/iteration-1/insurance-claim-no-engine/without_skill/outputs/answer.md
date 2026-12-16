# Claim API: action-based workflow บน Spring Boot 4.1.3 (ไม่ใช้ workflow engine)

ทำเสร็จแล้วครับ project อยู่ที่ `outputs/project/` (Java 21, Maven, H2 in-memory + Spring Data JPA)

รัน `mvn -o test` ผ่านหมด **35 tests, 0 failures** (unit 17 + integration 18) รัน concurrency test ซ้ำอีก 3 รอบก็ผ่านทุกรอบ ไม่มี flaky

## สรุปการออกแบบ

| โจทย์ | วิธีที่ใช้ |
|---|---|
| State machine ที่ไม่มี engine | `enum ClaimAction` เป็น **ตารางกลางที่เดียว** บอกว่า action ไหนเป็นของ role ไหน ทำได้จาก status อะไร และไปจบที่ status อะไร ตาราง guard ของ transition กับ `availableActions` ที่ส่งให้ client มาจากตารางนี้ทั้งคู่ เลยไม่มีทางไม่ตรงกัน |
| client ต้องรู้ว่าทำ action อะไรได้ | ทุก response มี `availableActions` ที่คำนวณตาม **status + role ของคนเรียก** (claimant กับ adjuster ดู claim เดียวกันจะได้ list ไม่เหมือนกัน) ตอน 409 ก็ส่ง `availableActions` กลับไปด้วย |
| กัน double submit จาก mobile retry | ทุก request ที่เปลี่ยน state ต้องมี header `Idempotency-Key` (ถ้าไม่มีได้ 428) server เก็บ response เดิมไว้ใน table `idempotency_record` ที่มี unique `(user_id, idempotency_key)` และเขียน **ใน transaction เดียวกับการเปลี่ยน state** พอ retry ด้วย key เดิมจะได้ response เดิมกลับไป พร้อม header `Idempotent-Replayed: true` ถ้าใช้ key เดิมแต่ body ไม่เหมือนเดิมจะได้ 422 |
| กัน lost update ตอนสอง adjuster แก้พร้อมกัน | JPA `@Version` ส่งออกไปเป็น `ETag` และ client ต้องส่ง `If-Match` กลับมาทุกครั้ง (ไม่มีได้ 428) ถ้า version ไม่ตรงได้ **412** ส่วนกรณีที่ request ผ่านการเช็ค If-Match พร้อมกันพอดี DB จะ `UPDATE ... WHERE version=?` แล้ว Hibernate โยน optimistic lock exception ซึ่งแปลงเป็น **409** |

### Endpoints

```
POST /claims                      -> 201 สร้าง DRAFT   (ต้องมี Idempotency-Key)
GET  /claims/{id}                 -> 200 + ETag + availableActions
POST /claims/{id}/actions         -> 200               (ต้องมี If-Match + Idempotency-Key)
     {"action":"SUBMIT_CLAIM","policyNumber":"POL-1","incidentDate":"2026-12-01","amount":15000.50}
     {"action":"ADD_EVIDENCE","fileIds":["file-1","file-2"]}
     {"action":"START_REVIEW"}
     {"action":"APPROVE","approvedAmount":12000}
     {"action":"REJECT","reason":"Policy lapsed"}
```

body เป็น polymorphic ด้วย `@JsonTypeInfo(property="action")` ไปที่ `sealed interface ClaimActionRequest` แต่ละ action มี record ของตัวเองและ validate เฉพาะ field ของตัวเอง (`@Past incidentDate`, `@Positive amount`, `@NotEmpty fileIds`, `@NotBlank reason`)

### State / role table

| status | CLAIMANT | ADJUSTER |
|---|---|---|
| DRAFT | SUBMIT_CLAIM, ADD_EVIDENCE | – |
| SUBMITTED | ADD_EVIDENCE | START_REVIEW |
| UNDER_REVIEW | – | APPROVE, REJECT |
| APPROVED / REJECTED | – | – |

### ลำดับการเช็คและ error (RFC 9457 `application/problem+json` ทุกตัวมี `code`)

1. replay ด้วย idempotency key ถ้าเคยทำสำเร็จแล้ว ส่ง response เดิมกลับ
2. `404 CLAIM_NOT_FOUND` รวมกรณีที่ claimant ขอดู claim ของคนอื่น (ไม่ตอบ 403 เพื่อไม่ให้รู้ว่า claim นั้นมีอยู่)
3. `403 ROLE_NOT_ALLOWED` เมื่อ role ทำ action นี้ไม่ได้
4. `412 STALE_VERSION` เมื่อ If-Match ไม่ตรง (ส่ง `currentVersion`, `currentStatus` และ `ETag` ใหม่กลับไป)
5. `409 ACTION_NOT_ALLOWED` เมื่อ status ไม่อนุญาต (ส่ง `currentStatus`, `availableActions` กลับไป)
6. `422 APPROVED_AMOUNT_EXCEEDS_CLAIMED` เมื่อ approvedAmount มากกว่า amount ที่ขอ
7. อื่นๆ: `400 VALIDATION_FAILED` (มี `errors[]`), `428 IF_MATCH_REQUIRED` / `IDEMPOTENCY_KEY_REQUIRED`, `422 IDEMPOTENCY_KEY_REUSED`, `409 CONCURRENT_MODIFICATION`, `409 REQUEST_IN_PROGRESS`

## Tests ที่ครอบคลุม

- `ClaimActionTest`: ตาราง availableActions ครบทุก status × role
- `ClaimTest`: domain rule ได้แก่ approve เกิน amount, submit ซ้ำ, evidence ซ้ำ (เก็บแบบ set), add evidence หลัง review
- `ClaimApiIntegrationTest` (`@SpringBootTest` + MockMvc + transaction จริง):
  - happy path ทั้ง approve และ reject โดยเช็ค `availableActions` ทุกขั้น
  - validation: incidentDate เป็นวันนี้ได้ 400, amount 0 ได้ 400, action ไม่รู้จักได้ 400
  - role ผิด 403, status ผิด 409, claim ของคนอื่น 404
  - **retry ด้วย key เดิม** ได้ response เดิม byte-for-byte และ version ขยับครั้งเดียว
  - **ยิง submit ซ้ำพร้อมกัน 5 request** ด้วย key เดิม ได้ transition เดียว
  - **adjuster A approve แล้ว B reject ด้วย ETag เดิม** B ได้ 412 และข้อมูลของ A ไม่ถูกทับ
  - **approve กับ reject ยิงพร้อมกัน 5 รอบ** ชนะได้แค่ 1 อีกตัวได้ 409 หรือ 412

## ข้อควรรู้ / สิ่งที่ต้องทำต่อก่อนขึ้น production

1. **Identity**: POC นี้อ่าน `X-User-Id` / `X-User-Role` จาก header ตรงๆ ของจริงต้องเอามาจาก JWT ผ่าน Spring Security เท่านั้น ไม่งั้น client ปลอม role เป็น ADJUSTER ได้
2. **Idempotency เมื่อ request ซ้ำมาถึงพร้อมกันเป๊ะ** (เช่นกดสองครั้งติดกัน): รับประกันว่า **state เปลี่ยนแค่ครั้งเดียว** แต่ request ที่แพ้อาจได้ 409/412 แทน replay 200 ให้ mobile retry ด้วย key เดิมอีกครั้ง หรือ GET แล้วจะเห็นผลที่ถูกต้อง ถ้าอยากให้ได้ replay เสมอ ต้องเปลี่ยนเป็นแบบ "จอง key เป็น IN_PROGRESS ใน transaction แยกก่อน"
3. **Idempotency TTL** ตั้งไว้ 24 ชม. (key ที่หมดอายุแล้วใช้ซ้ำได้) ควรมี scheduled job ไว้ purge record เก่า
4. **`@Past` ใช้ clock ของ JVM** ถ้า server เป็น UTC แต่ธุรกิจนับวันตาม Asia/Bangkok ช่วงตี 0 ถึง 7 โมงอาจตัดสินผิดไปหนึ่งวัน ควรตั้ง `ClockProvider` / timezone ให้ตรงกับธุรกิจ
5. **Schema** ตอนนี้ใช้ `ddl-auto: create-drop` กับ H2 ของจริงให้ใช้ Flyway + PostgreSQL ส่วน concurrency test ควรรันกับ Testcontainers Postgres ด้วย เพราะพฤติกรรม lock ของ H2 ไม่เหมือน Postgres 100%
6. **Audit trail**: ประกันภัยมักต้องมี history ว่าใครทำ action อะไรเมื่อไร ตอนนี้เก็บแค่ `reviewerId`/`updatedAt` ควรเพิ่ม table `claim_event` และใช้ outbox ถ้าต้องส่ง event ออกไปข้างนอก
7. **ถ้าวันหน้าใส่ workflow engine** (Camunda/Temporal): API contract (`/actions` + `availableActions` + ETag + Idempotency-Key) ใช้ต่อได้เหมือนเดิม เปลี่ยนแค่ข้างใน `ClaimService` ให้ไปถาม engine แทนตาราง `ClaimAction`

## ไฟล์หลัก

- `domain/ClaimAction.java`: state machine table
- `domain/Claim.java`: entity + `@Version` + domain guard
- `application/ClaimService.java`: ลำดับการเช็ค, transaction, flush เพื่อเช็ค version
- `idempotency/*`: เก็บและ replay response
- `api/ClaimActionRequest.java`: sealed polymorphic request + validation
- `api/ClaimController.java`, `api/ApiExceptionHandler.java`: HTTP + problem details
