# Review: 3 อาการของ backend debit card เทียบกับ spec v0.15.0

**สรุปสั้น: ผิด spec ทั้ง 3 ข้อ**

| # | อาการ | ที่ spec กำหนด | ผิดเพราะ |
|---|---|---|---|
| 1 | `CONFIRM` + token ไม่มี MFA + role ไม่ใช่ `CUSTOMER` → **403** | **401 `step-up-required`** | เช็ค role ก่อน step-up; spec ให้ step-up มาก่อน role |
| 2 | DOPA timeout → 503 แล้ว retry ด้วย key เดิมได้ **503 เดิมทุกครั้ง** | retry ต้อง**รัน action ใหม่** | 503 ถูกเก็บไว้ใต้ `Idempotency-Key` ทั้งที่ spec ห้ามเก็บ |
| 3 | `dateOfBirth` ผิด format → detail `Cannot deserialize value of type LocalDate from String "1990-13-45"` | detail บอก**แค่ชื่อ field ห้ามมีค่า** | echo ค่า PII (`x-pii`, `writeOnly`) กลับไปใน error + leak ชื่อ type ภายใน |

ข้างล่างอธิบายทีละข้อ: spec บอกอะไร, ทำไมถึงออกมาแบบนี้ใน Spring Boot, และควรแก้อย่างไร

---

## 1. CONFIRM ไม่มี MFA + role ผิด ได้ 403 → ต้องเป็น 401

### spec บอกอะไร
ส่วน "Rules for every action call" ใน `info.description` กำหนด check order ตายตัว:

> authentication (401) → unknown action (400) → **step-up (401) → role (403)** → `data` (400) → idempotency (replay, 409 or 422) → application visible (404) → `If-Match` (412) → status (409) → external check (503) → state change

และ `CONFIRM` เป็น sensitive action (RFC 9470) ต้องมี `acr = urn:bank:acr:mfa` และ `auth_time` ไม่เก่ากว่า 300 s ถ้าไม่ผ่านต้องตอบ:

```
HTTP/1.1 401
WWW-Authenticate: Bearer error="insufficient_user_authentication", acr_values="urn:bank:acr:mfa", max_age=300
Content-Type: application/problem+json

{ "type": "https://api.example.com/problems/step-up-required",
  "title": "Stronger authentication required", "status": 401, ... }
```

ดังนั้น request ที่**ทั้ง**ไม่มี MFA **และ** role ผิด ต้องเจอ step-up ก่อน → **401** ไม่ใช่ 403

### ทำไม order นี้ถึงสำคัญ
- session ที่ยังไม่ได้ทำ MFA (อาจเป็น token ที่ถูกขโมย) ไม่ควรได้รู้ว่า role ตัวเองทำ action นี้ได้หรือไม่ได้ 403 คือการบอกข้อมูลเรื่อง authorization ให้ session ที่ยังพิสูจน์ตัวตนไม่พอ
- client ได้ 401 + `WWW-Authenticate` ที่มี `acr_values`/`max_age` จึงรู้ว่าต้องทำ MFA ก่อน พอ step-up แล้วส่งใหม่ (key เดิมได้ เพราะ spec บอกว่า "nothing was stored") จึงค่อยได้ 403 `forbidden-action` ซึ่งเป็นคำตอบสุดท้ายที่ถูก

ข้อยกเว้นที่**ถูกต้อง**ให้ 403: action ที่ไม่ sensitive (เช่น `ACCEPT_PDPA_CONSENT`) + role ผิด → 403 ได้เลย หรือ `CONFIRM` + MFA สดแล้ว + role ผิด → 403

### สาเหตุที่มักเจอใน Spring Boot
ส่วนใหญ่ role ถูกเช็คก่อน code ของเราจะได้รันเลย:
- `@PreAuthorize("hasRole('CUSTOMER')")` บน controller/service method หรือ
- `authorizeHttpRequests(a -> a.requestMatchers("/debit-card-applications/**").hasRole("CUSTOMER"))`

ทั้งสองแบบ Spring Security จะโยน `AccessDeniedException` → 403 ก่อนที่เราจะรู้ด้วยซ้ำว่า action ใน body คืออะไร ซึ่งกับ Option B (`POST /{id}/actions` + `{action, data}`) role/step-up **ขึ้นกับ action ใน body** จึงทำที่ URL-level หรือ method annotation ไม่ได้อยู่แล้ว

### วิธีแก้
1. ให้ Spring Security ทำแค่ **authentication** (`.authenticated()`) สำหรับ path ของ application อย่าใส่ `hasRole` / `@PreAuthorize` สำหรับ actions
2. เช็ค step-up และ role ใน service ตาม order ของ spec:

```java
public Outcome act(ActionRequest in) {
    ActionEnvelope envelope = ActionEnvelope.read(in.body());
    ActionHandler<?> handler = registry.resolve(envelope.action());   // 400 unknown-action
    stepUp.check(handler.action(), in.actor());                       // 401 step-up-required  <-- ก่อน
    if (!in.actor().hasAnyRole(handler.allowedRoles())) {              // 403 forbidden-action  <-- หลัง
        throw new ActionForbiddenException(handler.action().name());
    }
    // ... data (400) -> Idempotency-Key/If-Match syntax -> idempotency store -> 404 -> 412 -> 409 -> 503
}
```

`StepUpPolicy.check` (sensitive = `VERIFY_DOPA`, `CONFIRM`):

```java
boolean strong = "urn:bank:acr:mfa".equals(actor.acr());
boolean fresh  = actor.authTime() != null
        && !actor.authTime().plus(Duration.ofSeconds(300)).isBefore(now)
        && !actor.authTime().isAfter(now.plusSeconds(60));   // clock skew เล็กน้อย
if (!strong || !fresh) throw new StepUpRequiredException(action.name(), acr, 300);
```

3. ใน `@RestControllerAdvice` map `StepUpRequiredException` → 401 พร้อม header ให้ตรงตัวอักษร:
   `Bearer error="insufficient_user_authentication", acr_values="urn:bank:acr:mfa", max_age=300`
4. step-up 401 เกิด**ก่อน** idempotency store เลยไม่มีอะไรถูกเก็บใต้ key ทำให้ client retry ด้วย key เดิมหลัง step-up ได้ตามที่ spec บอก
5. Test ที่ควรมี: support/ops token ไม่มี `acr` ส่ง `CONFIRM` → 401 + header ข้างบน; token เดียวกันที่มี MFA สด → 403 `forbidden-action`

---

## 2. DOPA timeout → 503 แล้ว retry ด้วย key เดิมได้ 503 เดิมตลอด

### spec บอกอะไร
ส่วน "Retries and external checks":

> **503 is not stored under the `Idempotency-Key`.** Only final outcomes (2xx and 4xx other than 409 `idempotency-request-in-progress`) are stored and replayed, so a retry with the same key runs the action again instead of replaying the 503.

response `DependencyUnavailable` ก็เขียนซ้ำว่า "This response is not stored under the `Idempotency-Key`: retry after `Retry-After` seconds with the same key and `If-Match`" และ problem catalog บอก client ว่า "Wait `Retry-After`, resend with the same key"

ระบบเราตอนนี้ replay 503 ที่เก็บไว้ (น่าจะมี `Idempotent-Replayed: true` ติดมาด้วย) ทำให้ client ที่ทำตาม spec **ติดอยู่ถาวร** จนกว่า key จะหมดอายุ 24 h หรือต้องเปลี่ยน key ซึ่งผิดหลัก idempotency (ความเสี่ยงที่จะส่ง VERIFY_DOPA ซ้ำโดยไม่มีการป้องกัน)

### ทำไมถึงเป็น final แค่ 2xx/4xx
- 503 = "ยังไม่ได้ทำอะไรเลย": application ไม่เปลี่ยน, DOPA attempt **ไม่ถูกนับ** จึงไม่ใช่ผลลัพธ์ของ request นั้น เป็นแค่ "ลองใหม่ทีหลัง"
- 409 `idempotency-request-in-progress` ก็เหมือนกัน คือเป็นสถานะชั่วคราว
- 2xx และ 4xx อื่น (400, 403, 404, 409 action-not-allowed, 412, 422) เป็นผลลัพธ์สุดท้าย ส่งซ้ำก็ได้คำตอบเดิม จึงเก็บและ replay ได้

### สาเหตุที่มักเจอ
idempotency ถูก implement แบบ "เก็บทุก response" เช่นใน filter / `HandlerInterceptor` / `ResponseBodyAdvice` ที่ save `status + body` ทุกครั้งหลัง controller จบ หรือ `@ExceptionHandler` ที่ save problem ทุกตัวลง idempotency table

### วิธีแก้
แยก "outcome สุดท้าย" ออกจาก "ล้มชั่วคราว" แล้ว**ลบ** row ของ key ทิ้งเมื่อเป็น 503 หรือ error ที่ไม่คาดคิด:

```java
private Outcome runRemembered(String scope, Supplier<StoredResponse> work) {
    try {
        return new Outcome(work.get(), false);           // 2xx เก็บใน tx เดียวกับ state change
    } catch (RuntimeException e) {
        Optional<StoredResponse> fin = problems.renderFinal(e);
        if (fin.isPresent()) idempotency.complete(scope, fin.get());   // 4xx final: เก็บ (tx แยก)
        else                 idempotency.abandon(scope);              // 503 / 500: ลบ row
        throw e;
    }
}

public Optional<StoredResponse> renderFinal(RuntimeException e) {
    if (e instanceof RequestInProgressException || e instanceof DependencyUnavailableException) {
        return Optional.empty();                         // ไม่ใช่ final -> ไม่เก็บ
    }
    return render(e).map(...);                           // 4xx อื่นเป็น final
}

@Transactional(propagation = REQUIRES_NEW)  // หรือ TransactionTemplate แบบ REQUIRES_NEW
public void abandon(String scopeKey) { repository.deleteById(scopeKey); }
```

ข้อควรระวังเมื่อแก้ (เป็นจุดที่แก้แล้วพังต่อได้ง่าย):
1. **ต้องลบ row ไม่ใช่แค่ "ไม่เขียน response"** ถ้า `begin()` insert row `IN_PROGRESS` ไว้แล้วไม่ลบ retry จะได้ 409 `idempotency-request-in-progress` แทน (จนกว่า timeout takeover ~60 s) ก็ยังผิดอยู่ดี
2. **row `IN_PROGRESS` ต้อง commit ใน transaction ของตัวเองก่อนเรียก DOPA** (`REQUIRES_NEW`) ไม่งั้น request ซ้ำที่เข้ามาระหว่าง DOPA ช้าจะมองไม่เห็นและเรียก DOPA ซ้ำได้ ตัว `abandon()` ก็ต้องเป็น `REQUIRES_NEW` เพื่อให้การลบ commit ได้แม้ exception จะ rollback transaction ข้างนอก
3. **อย่าเรียก DOPA ใน `@Transactional`** ให้ทำ 2 phase: phase 1 (read-only) เช็ค 404 → 412 → 409; เรียก DOPA นอก transaction ภายใต้ budget 5 s + circuit breaker (Resilience4j) → timeout/open ให้โยน `DependencyUnavailableException` → 503 + `Retry-After`; phase 2 reload, ถ้า `@Version` เปลี่ยนให้ตอบ 412, apply, `saveAndFlush`, เก็บ response ใน tx เดียวกัน
4. **DOPA 503 ต้องไม่นับ attempt**: แตะ aggregate (`attemptsRemaining`) หลังได้ผลจาก DOPA เท่านั้น
5. Test ที่ควรมี: stub DOPA ให้ timeout ครั้งแรก → 503 + `Retry-After`; ครั้งที่สองกลับมาปกติ → ส่ง key เดิม + `If-Match` เดิม → **200** (ไม่มี `Idempotent-Replayed`), `attemptsRemaining` ไม่ลด; ส่ง key เดิมอีกครั้ง → replay 200 เดิม

---

## 3. dateOfBirth ผิด format → detail echo ค่า "1990-13-45"

### spec บอกอะไร
- `dateOfBirth` ใน `VerifyDopaData` เป็น `format: date`, `writeOnly: true`, `x-pii: true`
- ส่วน "Personal data handling" → **Not in logs**: "Problem `detail` and `errors[].detail` name the field, never its value."
- เป็น `invalid-payload` (400, title `Invalid request data`) และต้องมี `errors[].pointer` ตาม RFC 6901 → `/data/dateOfBirth`

detail ปัจจุบัน `Cannot deserialize value of type LocalDate from String "1990-13-45"` ผิด 2 อย่าง:
1. **echo ค่า PII** (วันเกิด) กลับใน response ซึ่ง response อาจไปลง log ของ gateway/APM/client crash report และยังถูกเก็บใน idempotency store (4xx ถูกเก็บ) ทั้งที่ spec บอกว่า store ต้องไม่มีค่า `x-pii`
2. **leak รายละเอียด implementation** (ชื่อ Java type `LocalDate`, ข้อความของ Jackson) ซึ่งไม่ใช่สิ่งที่ client ควรนำไป parse; client ต้อง switch ที่ `type` + `pointer`

### สาเหตุที่มักเจอ
- ใช้ `@RequestBody VerifyDopaRequest` ให้ Jackson bind ตรง แล้วใน `handleHttpMessageNotReadable` เอา `ex.getMostSpecificCause().getMessage()` (หรือ `ex.getMessage()`) ไปใส่ `detail` ข้อความของ Jackson (2 และ 3) quote ค่า input เสมอ เช่น `from String "..."`
- หรือ log `ex.getMessage()` ไว้ใน handler ค่าเลยไปอยู่ใน log ด้วย

### วิธีแก้
Option B ควรอ่าน body เป็น 2 phase (`{action, data}` เป็น `JsonNode` ก่อน แล้วค่อย bind `data` เข้า record ของ action นั้น) แล้ว**แทนที่** ข้อความของ Jackson ด้วยข้อความกลางๆ เก็บไว้แค่ pointer:

```java
// strict mapper: Jackson 3 ignore unknown field เป็น default -> ต้องเปิดเอง
this.strictMapper = jsonMapper.rebuild()
        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
        .build();

try {
    value = strictMapper.treeToValue(dataNode, VerifyDopaData.class);
} catch (JacksonException e) {
    throw new InvalidPayloadException("The data for VERIFY_DOPA is invalid.",
            List.of(new FieldProblem(pointerOf("/data", e), safeDetail(e))));
}

static String safeDetail(JacksonException e) {
    if (e instanceof UnrecognizedPropertyException u) {
        return "Unrecognized field \"" + u.getPropertyName() + "\"";   // ชื่อ field ไม่ใช่ค่า
    }
    return "has the wrong type or format";                            // ห้ามใช้ e.getMessage()
}

static String pointerOf(String base, JacksonException e) {            // RFC 6901, escape ~ และ /
    StringBuilder sb = new StringBuilder(base);
    for (JacksonException.Reference ref : e.getPath()) {
        if (ref.getPropertyName() != null) sb.append('/').append(escape(ref.getPropertyName()));
        else if (ref.getIndex() >= 0)      sb.append('/').append(ref.getIndex());
    }
    return sb.toString();
}
```

ผลที่ควรได้:

```json
{
  "type": "https://api.example.com/problems/invalid-payload",
  "title": "Invalid request data",
  "status": 400,
  "detail": "The data for VERIFY_DOPA is invalid.",
  "errors": [ { "pointer": "/data/dateOfBirth", "detail": "has the wrong type or format" } ]
}
```

เพิ่มเติมเพื่อปิดทุกทาง:
- `handleHttpMessageNotReadable` (body ไม่ใช่ JSON) ให้ตอบ detail คงที่ pointer `""` อย่าใช้ข้อความ exception
- Bean Validation ใช้ข้อความที่ quote **กฎ** ไม่ใช่ค่า (เช่น `must match "^[0-9]{13}$"` ตาม example ใน spec) อย่าใช้ `${validatedValue}` ใน message template; `@Past` ให้ `must be a date in the past`
- override `toString()` ของ `VerifyDopaData` / `DopaCheck` / `CreateApplicationData` ให้ return `...[redacted]` กันหลุดเข้า log โดยบังเอิญ
- 500 handler log แค่ exception type + stack ไม่ log body / message ที่มีค่า
- อย่าเปิด request body logging (`CommonsRequestLoggingFilter`, Logbook ฯลฯ) สำหรับ `/actions` และ create
- Test: ส่ง `dateOfBirth: "1990-13-45"` → assert ว่า body ไม่มี substring `1990-13-45` และไม่มี `LocalDate`, pointer = `/data/dateOfBirth`; ทำแบบเดียวกันกับ `citizenId`, `laserCode`

---

## ตรวจหลังแก้

1. `mvn test` (เพิ่ม test 3 ชุดข้างบน)
2. รัน black-box conformance ของ skill กับ service ใน profile ที่ใช้ stub DOPA + HS256 test token:
   ```bash
   java -jar target/*.jar --spring.profiles.active=conformance --server.port=18080 &
   python3 skills/debit-card-api-springboot/scripts/conformance.py --base-url http://localhost:18080/v1
   ```
   script นี้มี check สำหรับทั้ง 3 จุด (step-up ก่อน role, 503 ไม่ถูกเก็บ, error ไม่ echo ค่า) ต้องได้ `N passed, 0 failed` (ถ้า service ใช้ token/stub คนละแบบ ต้องทำ conformance profile ตาม `references/conformance-contract.md` ก่อน) และหยุด server ที่ start เองหลังรันเสร็จ

ถ้า copy ของ spec ที่ทีมใช้ต่างจาก v0.15.0 ใน skill (เช่น check order หรือค่า `acr`) ควร diff กันก่อน ทั้งหมดข้างบนอ้างอิง v0.15.0
