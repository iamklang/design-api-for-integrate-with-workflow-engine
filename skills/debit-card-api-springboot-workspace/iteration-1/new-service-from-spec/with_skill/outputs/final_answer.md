# debit-card-service: Spring Boot implementation ของ spec v0.15.0

**สรุป:** project พร้อมแล้ว `mvn test` ผ่าน 24/24 และ conformance แบบ black-box ผ่าน **95 passed, 0 failed, 0 warnings (CONFORMANCE OK)** โดย validate response body กับ JSON schema ของ spec ด้วย (ติดตั้ง `jsonschema` แล้ว) ส่วน risk engine, DOPA และ account lookup ยังเป็น stub ตามที่ขอ

## สิ่งที่สร้าง

project: `debit-card-service/` (Boot 4.1.3, Java 21, Maven, groupId `com.bank`, artifactId `debit-card-service`, package `com.bank.cards`)

ทำโดย adapt reference implementation ที่ผ่านการ test แล้วของ skill แทนการเขียนใหม่จากความจำ แล้ว rename package จาก `com.example.debitcard` เป็น `com.bank.cards` ทุกไฟล์ (92 ไฟล์ .java)

| Package | สิ่งที่ทำ | ส่วนของ spec |
|---|---|---|
| `com.bank.cards.domain` | aggregate `DebitCardApplication`, `ApplicationStatus`, `ActionType` (transition table ที่ใช้ร่วมกับ `allowedActions`), evidence, enums | Flow, StepResults, Rejection, expiry |
| `com.bank.cards.application.command` / `.handler` | record ต่อ action (strict `data`), `ThaiCitizenId` check digit และ handler ต่อ step: `precheck` → `callExternal` → `apply` | request schemas, behaviour ของแต่ละ step |
| `com.bank.cards.application` | `DebitCardApplicationService.act()` (ลำดับการ check ตาม spec), `IdempotencyService`, `IfMatch`, `StepUpPolicy`, `ExternalCallGuard` (timeout 3 s / 5 s + circuit breaker), `ExpiryJob`, `DocumentCatalog` | rules ของทุก action call, retry, PII, documents |
| `com.bank.cards.application.port` | `RiskEngine`, `DopaVerifier`, `AccountDirectory` | port ไปยังระบบภายนอก |
| `com.bank.cards.api` | controllers, problem catalog แบบ RFC 9457, 401 entry point, `ResponseWriter` (ETag และ deprecation headers) | errors, headers |
| `com.bank.cards.config` | Security (JWT resource server), `ApiHeadersFilter` (`Cache-Control: no-store`), Clock | security, caching |
| `com.bank.cards.adapter.stub` | stub ของ risk, DOPA และ account (เปิดเมื่อ `debitcard.stubs.enabled=true` ซึ่งตั้งไว้ใน profile `conformance` เท่านั้น) | conformance contract |

ลำดับการ check ใน `act()` เป็นไปตาม spec:
401 → unknown action 400 → step-up 401 → role 403 → `data` 400 → idempotency → 404 → `If-Match` 412 → status 409 → external 503 → state change

## หลักฐานว่าตรง spec

- **`mvn clean package` บน JDK 21.0.10:** Tests run: 24, Failures: 0, Errors: 0 → BUILD SUCCESS (ดูไฟล์ `mvn_test_output.txt`)
  - domain transitions 7 tests
  - ThaiCitizenId 2 tests
  - registry/headers 3 tests
  - VerifyDopaHandler 1 test
  - MockMvc API 11 tests: happy path จนถึง CONFIRMED, 412/428, idempotency replay/reuse, step-up ก่อน role, 409 พร้อม `allowedActions`, strict data และ error ที่ไม่ echo ค่า, 404 ข้ามลูกค้า, document digest, DOPA mismatch, expiry และ 503 ที่ไม่ถูก store
- **Conformance:** รัน jar ด้วย `--spring.profiles.active=conformance --server.port=18090` แล้วรัน `conformance.py --base-url http://localhost:18090/v1`
  - ผลคือ `95 passed, 0 failed, 0 warnings` / `CONFORMANCE OK` (ดูไฟล์ `conformance_output.txt`)
  - check ที่สำคัญซึ่งผ่านแล้ว:
    - `check order: step-up (401) before role (403)`: CONFIRM ที่ไม่มี MFA ได้ 401 `step-up-required` พร้อม challenge ตาม RFC 9470 ไม่ใช่ 403
    - `503 is not stored: same key runs again -> 200` และ `after 503 nothing changed (status and ETag)`
    - `a final 4xx is stored and replayed under its key`
- server ที่ start ไว้ถูก stop ด้วย PID ของตัวเองแล้ว (port 18090 ว่าง) และลบ `target/` แล้ว

## สิ่งที่ยังเป็น stub หรือ placeholder (ต้องทำก่อน go-live)

**Adapters (ยังไม่มีตัวจริง)**
- `RiskEngine`: ต้องเป็น read-only, HTTP timeout ต้องต่ำกว่า 3 s และควรคืน `ruleSetVersion`
- `DopaVerifier`: HTTP timeout ต้องต่ำกว่า 5 s, map ผล normal/abnormal เป็น `MATCHED`/`NOT_MATCHED` และห้าม log input
  - ยังไม่ได้ยืนยันว่า DOPA ต้องการวันเกิดแบบ พ.ศ. หรือ ค.ศ.
- `AccountDirectory`: ต้องต่อกับ core banking
- ไม่ได้เดา remote API shape ของระบบเหล่านี้ ต้องลบ stub ออกจาก production artifact หรือทำให้ตั้ง `debitcard.stubs.enabled` ใน prod ไม่ได้

**Security**
- ต้องตั้ง `spring.security.oauth2.resourceserver.jwt.issuer-uri` และ audience validation ให้ชี้ไปที่ IdP ของธนาคาร
- HS256 secret ใน `application-conformance.yaml` ใช้กับ test เท่านั้น
- ต้องยืนยันกับ IdP ว่าค่า `acr` คือ `urn:bank:acr:mfa` และ `max_age` คือ 300 s
- ต้องยืนยันชื่อ claim `roles` และ mapping จาก client id ไปเป็น channel (`debitcard.channels`)

**Data**
- ตอนนี้ใช้ H2 และ `ddl-auto: update` ต้องเปลี่ยนเป็น Flyway สำหรับตาราง `debit_card_application`, `pdpa_consent_purpose` และ `idempotency_record`
- ยังต้องกำหนด retention ของ evidence และ consent ส่วน idempotency rows ถูก purge หลัง 24 h

**Spec placeholders**
- TTL 30 วัน (`application-ttl: P30D`)
- เนื้อหาเอกสาร market conduct และ PDPA ใน `resources/documents/` พร้อม version
- `problem-base-uri` (`https://api.example.com/problems/`)
- deprecation headers ปิดไว้ default แต่เปิดใน profile conformance เพื่อ test format

**Compliance ที่ spec ระบุว่ายังไม่ได้ verify**
- PDPA: ใช้ฐาน contract หรือ consent
- AML: HIGH risk ต้อง reject หรือ refer
- evidence ที่ BoT market conduct ต้องการ
- field ของ DOPA

## Spec nuances ที่ควรรู้

- **ETag เก่าหลัง expiry:** เมื่อ application expire ระบบจะ bump version ดังนั้น client ที่ยังถือ ETag เก่าจะได้ 412 ก่อนที่จะเห็น 409 `EXPIRED` เพราะ `If-Match` ถูก check ก่อน status
- **428 ไม่ถูก store:** 428 (ไม่มี `If-Match`) ไม่ถูก store ไว้ใต้ Idempotency-Key จึง retry ด้วย key เดิมหลังเติม header ได้
- **`data` ว่าง:** `{"action":"X"}` กับ `{"action":"X","data":{}}` นับเป็น request เดียวกันใน fingerprint
- **DOPA ช้าเกิน 5 s:** ถ้าเกิดบ่อย spec แนะนำให้เปลี่ยน `VERIFY_DOPA` เป็น 202 พร้อม status `VERIFYING_DOPA`
