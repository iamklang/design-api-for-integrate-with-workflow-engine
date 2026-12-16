# ใส่ step ไว้ใน path แล้วเก็บ action-in-body ไว้ให้ workflow ที่ตั้งค่าได้

**คำตอบสั้น:** ถ้าทีมต้องการ generic endpoint ตัวเดียว และชุด step รู้ตั้งแต่ตอน design (PERSONAL_INFO, INCOME, DOCUMENTS แล้ว CONFIRM) ให้เลือก **Option A คือ `PUT /loan-applications/{id}/steps/{step}`** โดยฝั่ง server ใช้ handler ตัวเดียวที่ dispatch ตาม `{step}` แต่ **contract ที่เผยแพร่ให้เขียนเป็น path คงที่ทีละ step** (`/steps/personal-info`, `/steps/income`, `/steps/documents`) ซึ่ง OpenAPI 3.1.1 อนุญาต และทำให้ body มี type เดียวต่อ operation ([OAS 3.1.1 Paths](https://spec.openapis.org/oas/v3.1.1.html#paths-object)) ส่วน confirm และ cancel ให้เป็น `POST /confirmation` และ `POST /cancellation` เพราะเป็นคำสั่ง ไม่ใช่การแทนที่ข้อมูล **Option B คือ `POST /loan-applications/{id}/actions` + `{ "action": "SUBMIT_INCOME", "data": {...} }`** สร้างได้จริงและสะอาดใน Java 21 (sealed interface + Jackson 3 polymorphism ที่ทดสอบแล้วใน Boot 4.1.3) แต่ต้องจ่ายต้นทุนสี่ก้อนที่ A ไม่ต้องจ่าย ได้แก่ Spring Security ตั้งกฎต่อ action ที่ URL ไม่ได้เพราะ "Spring Security only matches paths" ([Spring Security: Authorize HTTP requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)), Apigee ต้อง parse body ด้วย ExtractVariables ซึ่งทำงานเฉพาะเมื่อ `Content-Type` เป็น `application/json` ([Apigee ExtractVariables](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/extract-variables-policy)), metric tag ต่อ action ใส่ได้หลัง deserialize เท่านั้น และ idempotency fingerprint ต้องรวม `action` ไว้ด้วย ใช้ B เมื่อ action เป็น **ข้อมูลที่ตั้งค่าได้ตอน runtime** แบบ Jira transitions หรือเป็น BFF ภายในที่ทีมเดียวดูแลและไม่มี policy ต่อ action ที่ gateway จุดที่สำคัญสำหรับการตัดสินใจคือ **ตั้งแต่ชั้น use case ลงไปถึง Camunda 8 ทั้งสอง option เหมือนกันทุกบรรทัด** (registry ของ handler, transition table, outbox, การ publish message ที่มีชื่อแยกต่อ step) ความต่างทั้งหมดอยู่ในห้าชั้นบน คือ client, gateway, security, binding และรูปแบบ error ดังนั้นถ้าเลือกผิดก็ย้ายได้โดยไม่ต้องแตะ domain รายงานนี้อ้างอิง Spring Boot 4.1.3 ซึ่ง BOM pin ไว้ที่ Spring Framework 7.0.11, Jackson 3.1.8 และ Hibernate Validator 9.1.6 (วัดจากโปรเจกต์ทดลอง) และ Camunda 8.10 เท่านั้น

---

## วิธีอ่าน: ป้ายหลักฐาน สิ่งที่วัดจริง และเวอร์ชันที่ขัดกัน

รายงานใช้ป้ายสี่แบบ **[Official]** คือ spec, RFC, เอกสารอ้างอิงของ vendor (Spring, Camunda, Apigee, Atlassian, Stripe) และ guideline ที่เผยแพร่เป็นทางการ (Zalando, Google AIP, Azure) **[Vendor/Blog]** คือ GitHub issue/PR, เอกสารของเครื่องมือ (openapi-generator, Jackson repo), forum และ community **[Inference]** คือข้อสรุปของผู้เขียนที่ประกอบจากแหล่งข้างต้น **[Measured]** คือพฤติกรรมที่ทีมวิจัยวัดเองเมื่อ 2026-12-15 ด้วยโปรเจกต์ทิ้งได้บน Spring Boot 4.1.3 แบบ offline จาก `~/.m2` ทดสอบด้วย `@WebMvcTest` + MockMvc (ชุด E1 ถึง E4) และอ่าน signature ด้วย `javap` จาก jar จริง ซอร์สของการทดลองอยู่ใน scratchpad ชั่วคราว `/private/tmp/claude-501/s/779808789750/scratchpad/exp` ซึ่งอาจถูกลบเมื่อ reboot ข้อความ [Measured] จึงไม่มีลิงก์ภายนอก แต่ถ้ามีเอกสารที่เกี่ยวข้องจะแนบลิงก์ไว้คู่กัน **โค้ด, YAML, XML และ HTTP ทุกชิ้นในรายงานนี้เป็น illustrative** เขียนขึ้นเพื่ออธิบาย ไม่ได้คัดลอกจากแหล่งใด ชิ้นที่ตรงกับการทดลองได้ compile และรันแล้ว แต่ pipeline ทั้งหมดไม่ได้ compile เป็นหน่วยเดียว จุดที่ยืนยัน API ไม่ได้ติดป้าย **[unverified]** ไว้

| Component | เวอร์ชันที่ใช้อ้างอิง | หมายเหตุ / ความขัดแย้ง |
|---|---|---|
| Spring Boot | 4.1.3 | BOM pin `spring-framework` **7.0.11**, `jackson-databind` **3.1.8**, `hibernate-validator` **9.1.6.Final**, `spring-data-bom` 2026.0.3 [Measured] |
| Spring Framework docs | 7.1.0 | **ขัดกับ BOM:** docs 7.1 บอกว่า "As of 7.1, the `ProblemDetail` instance field is no longer set to the request path" ([Spring: Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)) แต่ 7.0.11 ที่วัดได้ยังใส่ `instance` ให้ [Measured] ให้ set `instance` เองถ้า client พึ่งค่านี้ |
| Spring Security docs | 7.2.0 | 7.x ใช้ `PathPatternRequestMatcher` แทน `AntPathRequestMatcher` ([migration-7](https://docs.spring.io/spring-security/reference/6.5/migration-7/web.html)) แต่หน้า 7.2.0 ยังเขียนว่า "Ant is the default language" ([authorize-http-requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)) |
| Camunda | 8.10, client javadoc 8.10.0-alpha3, bytecode 8.8.3 | `businessId(...)` มีเฉพาะ 8.10 ([PublishMessageCommandStep3](https://javadoc.io/static/io.camunda/camunda-client-java/8.10.0-alpha3/io/camunda/client/api/command/PublishMessageCommandStep1.PublishMessageCommandStep3.html)); starter 8.10 bundle Boot 4.1.x ([Camunda Spring Boot Starter](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/)) |
| openapi-generator | v7.28.0 | ตาราง feature ของ `spring` ยังติด ✗ ที่ `oneOf` แม้จะมี option `useOneOfInterfaces` ([spring generator docs](https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/spring.md), [releases](https://github.com/OpenAPITools/openapi-generator/releases)) |
| springdoc-openapi | 3.x (Boot 4.1.x คู่กับ 3.1.x–3.2.x) | ([springdoc FAQ](https://springdoc.org/faq.html)) |
| Idempotency-Key | draft-ietf-httpapi-idempotency-key-header-09 | ยังเป็น Internet-Draft ไม่ใช่ RFC ([Datatracker](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/)) |

---

## คำตัดสิน ผลที่ตามมา ข้อยกเว้น และกฎตัดสินใจ

**ข้อแนะนำ:** ลำดับความชอบสำหรับ wizard ที่ step ตายตัวคือ endpoint ต่อ step (baseline) ก่อน แล้วจึงเป็น A แล้วจึงเป็น B ถ้าทีมยืนยันจะใช้ endpoint เดียว ให้ใช้ A แบบที่ contract ประกาศ path คงที่ทีละ step (เรียกในรายงานนี้ว่า A-(ii)) แต่ server รับทุก step ผ่าน handler เดียว เมื่อทำแบบนี้ A จะต่างจาก baseline แค่ prefix `/steps/` กับการที่ server มี handler ตัวเดียว **[Inference]**

ผลที่ตามมาของ A มีสามข้อหลัก ข้อแรก Spring แปลง path variable เป็น enum แบบ case-sensitive โดย default `documents` และ `personal-info` จึงได้ **400** `MethodArgumentTypeMismatchException` แม้เปิด problem details แล้วก็ตาม ต้องลงทะเบียน `Converter<String, Step>` เองและ remap เป็น 404 [Measured] ข้อสอง ถ้าใช้ `@RequestBody JsonNode` แล้วแปลง type ตาม step เอง จะเสีย `@Valid` อัตโนมัติ ต้อง validate ด้วย `jakarta.validation.Validator` เอง [Inference] ข้อสาม key `uri` ของ metric คือ "URI pattern for the matching handler" ทุก step จึงรวมอยู่ใน series `/loan-applications/{id}/steps/{step}` เดียว ต้องเพิ่ม tag `loan.step` เอง ([Spring Framework Observability](https://docs.spring.io/spring-framework/reference/integration/observability.html)) แต่ข้อดีที่ยังอยู่ครบคือ gateway, Spring Security และ access log ยังเห็น step จาก URL

ผลที่ตามมาของ B หนักกว่า ข้อแรก กฎ authorization ต่อ action ต้องย้ายจาก filter ไปอยู่หลัง Jackson deserialize ผู้ที่ไม่มีสิทธิ์จึงทำให้ server parse body ได้จนถึง size limit และ security review ที่อ่านจาก URL rule จะไม่เห็น policy ต่อ step [Inference] ข้อสอง Apigee ต้องอ่าน body ทุก request และถ้าไม่มี flow catch-all ที่ fail-closed client ที่ส่ง `text/plain` จะข้าม scope และ quota ต่อ action ไปได้ ([Apigee ExtractVariables](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/extract-variables-policy)) [Inference] ข้อสาม request ที่ล้มก่อน deserialize (400 JSON เสีย, 413, 415) จะไม่มี action ติดอยู่ใน metric และ log [Inference] ข้อสี่ ทุก action ใช้ URI เดียวกัน key ของ idempotency จึงต้องรวม action ไว้ใน fingerprint ไม่อย่างนั้น key ที่ client ใช้ซ้ำโดยผิดพลาดอาจ replay response ของ INCOME ให้คำขอ CONFIRM ซึ่ง draft-09 ยอมให้เกิดได้ถ้าไม่มี fingerprint ([draft-09](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/))

**ข้อยกเว้น:** ใช้ B เมื่อชุด action เป็นข้อมูลที่ admin หรือ tenant ตั้งค่าเอง (approve, reject, reassign, ส่งกลับแก้) ไม่ใช่ contract ที่ทีม API เป็นเจ้าของ แบบเดียวกับที่ Jira ใช้ `POST /issue/{key}/transitions` คู่กับ `GET` เพื่อค้นหา transition ที่ทำได้ ([Jira Cloud OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)) หรือเมื่อเป็น BFF ภายในที่ทีมเดียวดูแลทั้ง SPA และ API และไม่ต้องการ scope/quota ต่อ action ที่ edge ส่วนกรณีที่ **step เป็น dynamic แต่ยังเป็น "step กรอกข้อมูล"** ให้ใช้ A ที่รับ `data: object` คู่กับ `GET /loan-applications/{id}/steps/{step}/schema` และ validate ตอน runtime ด้วย networknt json-schema-validator 3.x (Java 17+, Jackson 3, ใช้ draft 2020-12 เป็นค่า default) ([networknt/json-schema-validator](https://github.com/networknt/json-schema-validator)) เพราะยังรักษา policy ระดับ path ไว้ได้ **[Inference]**

**กฎตัดสินใจ:** ถ้า step ใดต้องมี scope, quota, metric หรือ audit แยกจาก step อื่นที่ gateway หรือ filter ชื่อ step ต้องอยู่ใน URL (baseline หรือ A) ถ้า action เป็นข้อมูลตอน runtime และ policy ทั้งหมดตัดสินใน use case ได้ ให้ใช้ B พร้อม discovery endpoint ไม่ว่าจะเลือกแบบไหน ชื่อ message ของ Camunda ต้องแยกต่อ step และห้ามเปิด engine task key ให้ client

---

## แกนกลางที่ A และ B ใช้ร่วมกัน: ตั้งแต่ use case ลงไปถึง Camunda 8

ส่วนนี้เขียนครั้งเดียวแล้วใช้ทั้งสอง option ความต่างของ A กับ B คือแค่วิธีสร้าง `WorkflowCommand(id, step, payload, expectedVersion, idempotencyKey)` จาก HTTP request **[Inference]**

### Step enum เป็นแหล่งความจริงเดียวของ slug, action และชื่อ message

```java
// ILLUSTRATIVE
public enum Step {
    PERSONAL_INFO("personal-info", "SUBMIT_PERSONAL_INFO", "loan.personal-info.submitted"),
    INCOME       ("income",        "SUBMIT_INCOME",        "loan.income.submitted"),
    DOCUMENTS    ("documents",     "SUBMIT_DOCUMENTS",     "loan.documents.submitted"),
    CONFIRM      ("confirm",       "CONFIRM",              "loan.application.confirmed"),
    CANCEL       ("cancel",        "CANCEL",               "loan.application.cancelled");

    private final String slug, action, messageName;
    Step(String slug, String action, String messageName) {
        this.slug = slug; this.action = action; this.messageName = messageName;
    }
    private static final Map<String, Step> BY_SLUG = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(Step::slug, Function.identity()));

    public static Optional<Step> fromSlug(String raw) {
        return raw == null ? Optional.empty() : Optional.ofNullable(BY_SLUG.get(raw));
    }
    public String slug() { return slug; }
    public String action() { return action; }
    public String messageName() { return messageName; }
}
```

**[Inference]** ชื่อ message ต้องแยกต่อ step (`loan.income.submitted`) อย่าใช้ชื่อกลาง `loan.step.submitted` + variable เพราะ endpoint แบบ generic ชวนให้ทำแบบนั้น ถ้าใช้ชื่อกลาง message INCOME ที่ถูก retry มาช้าอาจไป correlate กับ catch event ของ step ถัดไปที่ใช้ชื่อเดียวกัน

### Payload DTO และ shared OpenAPI components

```java
// ILLUSTRATIVE – Jakarta Validation on records (Hibernate Validator 9.1.6 in Boot 4.1.3)
public sealed interface StepPayload
        permits PersonalInfoPayload, IncomePayload, DocumentsPayload, ConfirmPayload, CancelPayload {}

public record PersonalInfoPayload(
        @NotBlank @Size(max = 100) String firstName,
        @NotBlank @Size(max = 100) String lastName,
        @NotNull @Past LocalDate dateOfBirth,
        @NotBlank @Pattern(regexp = "\\d{4}") String nationalIdLast4) implements StepPayload {}

public record IncomePayload(
        @NotNull EmploymentType employmentType,
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal monthlyIncome,
        @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
        @Size(max = 200) String employerName) implements StepPayload {
    public enum EmploymentType { SALARIED, SELF_EMPLOYED, CONTRACT }
}

public record DocumentsPayload(@NotEmpty @Size(max = 10) List<@NotNull UUID> documentIds) implements StepPayload {}
public record ConfirmPayload(@NotBlank String acceptedTermsVersion) implements StepPayload {}
public record CancelPayload(@NotNull Reason reason, @Size(max = 500) String comment) implements StepPayload {
    public enum Reason { CUSTOMER_REQUEST, DUPLICATE, OTHER }
}
```

```yaml
# ILLUSTRATIVE – shared components (OpenAPI 3.1.1), referenced by both A and B
openapi: 3.1.1
info: { title: Loan Application API, version: 1.0.0 }
components:
  parameters:
    ApplicationId: { name: id, in: path, required: true, schema: { type: string, format: uuid } }
    IfMatch:
      name: If-Match
      in: header
      required: true                 # missing -> 428 (RFC 6585 §3)
      schema: { type: string, examples: ['"7"'] }
    IdempotencyKey: { name: Idempotency-Key, in: header, required: true, schema: { type: string, maxLength: 64 } }
  headers:
    ETag: { schema: { type: string, examples: ['"8"'] } }
  schemas:
    AllowedAction:
      type: object
      required: [action, method, href]
      properties:
        action: { type: string, examples: [SUBMIT_INCOME], description: Open set. Clients MUST ignore unknown values. }
        method: { type: string, enum: [PUT, POST] }
        href:   { type: string, format: uri-reference }
    LoanApplication:
      type: object
      required: [id, status, currentStep, allowedActions]
      properties:
        id: { type: string, format: uuid }
        status: { type: string, examples: [IN_PROGRESS, SUBMITTED, CANCELLED] }
        currentStep: { type: [string, 'null'], examples: [DOCUMENTS] }
        allowedActions: { type: array, items: { $ref: '#/components/schemas/AllowedAction' } }
    PersonalInfo:
      type: object
      required: [firstName, lastName, dateOfBirth, nationalIdLast4]
      properties:
        firstName: { type: string, minLength: 1, maxLength: 100 }
        lastName:  { type: string, minLength: 1, maxLength: 100 }
        dateOfBirth: { type: string, format: date }
        nationalIdLast4: { type: string, pattern: '^[0-9]{4}$' }
    Income:
      type: object
      required: [employmentType, monthlyIncome, currency]
      properties:
        employmentType: { type: string, enum: [SALARIED, SELF_EMPLOYED, CONTRACT] }
        monthlyIncome: { type: number, exclusiveMinimum: 0 }
        currency: { type: string, pattern: '^[A-Z]{3}$' }
        employerName: { type: string, maxLength: 200 }
    Documents:
      type: object
      required: [documentIds]
      properties:
        documentIds: { type: array, minItems: 1, maxItems: 10, items: { type: string, format: uuid } }
    ConfirmData:
      type: object
      required: [acceptedTermsVersion]
      properties: { acceptedTermsVersion: { type: string } }
    CancelData:
      type: object
      required: [reason]
      properties:
        reason: { type: string, enum: [CUSTOMER_REQUEST, DUPLICATE, OTHER] }
        comment: { type: string, maxLength: 500 }
    Problem:                          # RFC 9457 §3.1 + extension members (§3.2)
      type: object
      properties:
        type: { type: string, format: uri-reference }
        title: { type: string }
        status: { type: integer }
        detail: { type: string }
        instance: { type: string, format: uri-reference }
    ValidationProblem:
      allOf:
        - $ref: '#/components/schemas/Problem'
        - properties:
            errors:
              type: array
              items:
                type: object
                required: [pointer, detail]
                properties: { pointer: { type: string }, detail: { type: string } }
    StateConflictProblem:
      allOf:
        - $ref: '#/components/schemas/Problem'
        - properties:
            currentStep: { type: string }
            allowedActions: { type: array, items: { type: string } }
  responses:
    ApplicationOk:
      description: Updated application
      headers: { ETag: { $ref: '#/components/headers/ETag' } }
      content: { application/json: { schema: { $ref: '#/components/schemas/LoanApplication' } } }
    BadRequest:  { description: Schema violation, content: { application/problem+json: { schema: { $ref: '#/components/schemas/ValidationProblem' } } } }
    NotFound:    { description: Unknown application or step, content: { application/problem+json: { schema: { $ref: '#/components/schemas/Problem' } } } }
    Conflict:    { description: Not allowed in current state, content: { application/problem+json: { schema: { $ref: '#/components/schemas/StateConflictProblem' } } } }
    PreconditionFailed:   { description: Stale If-Match, content: { application/problem+json: { schema: { $ref: '#/components/schemas/Problem' } } } }
    PreconditionRequired: { description: Missing If-Match, content: { application/problem+json: { schema: { $ref: '#/components/schemas/Problem' } } } }
    Unprocessable: { description: Business-rule violation, content: { application/problem+json: { schema: { $ref: '#/components/schemas/ValidationProblem' } } } }
```

**[Official]** `action` และ `status` ใน response ถูกทำเป็น open set (ใช้ `examples` แทน `enum`) เพราะ Zalando ระบุว่า JSON Schema `enum` "is per definition a closed set of values" และ client ควร "either be agnostic or provide default behavior for unknown values" ([Zalando #112](https://opensource.zalando.com/restful-api-guidelines/#112), [#108](https://opensource.zalando.com/restful-api-guidelines/#108)) **[Inference]** ข้อนี้สำคัญกับทั้งสาม design เพราะทุกครั้งที่เพิ่ม step ค่าใน response จะเพิ่ม และ client ที่ใช้ `switch` แบบ exhaustive จะพัง

**[Measured] ช่องว่างระหว่าง contract กับ runtime:** ใน Boot 4.1.3 ค่า default ของ Jackson 3 **ไม่สนใจ property ที่ไม่รู้จัก** body `{"action":"CONFIRM","data":{"accepted":true,"bogus":1},"x":2}` ได้ 200 ([Migrating to Jackson 3](https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md) ระบุว่า `FAIL_ON_UNKNOWN_PROPERTIES` เป็น "disabled in 3.0") ถ้า contract ใส่ `unevaluatedProperties: false` แต่ server ยอมรับ field แปลกปลอม contract กับพฤติกรรมจริงจะไม่ตรงกัน ทางเลือกคือตั้ง `spring.jackson.deserialization.fail-on-unknown-properties=true` ทั้งแอป ซึ่งวัดแล้วได้ 400 `HttpMessageNotReadableException` แต่ detail เป็นแค่ "Failed to read request" ต้อง override handler ถ้าจะบอกชื่อ field **[Measured]** หรือเปิด `FAIL_ON_UNKNOWN_PROPERTIES` ใน mapper ที่ใช้กับคำสั่ง (ชื่อ property ของ Boot 4.1 สำหรับเรื่องนี้ **[unverified]**) หรือเอา `unevaluatedProperties: false` ออกจาก contract แล้วระบุว่า server ไม่สนใจ field ที่ไม่รู้จัก ตัวอย่าง YAML ข้างบนเลือกทางที่สอง เพื่อเลี่ยงกับดักของ `unevaluatedProperties` ที่มองไม่เห็น property ข้าง subschema เมื่อประกอบ schema ด้วย `allOf` ([JSON Schema: unevaluatedProperties](https://json-schema.org/understanding-json-schema/reference/object#unevaluatedproperties))

### Handler registry, transition table และ use case

```java
// ILLUSTRATIVE
public interface StepHandler<P extends StepPayload> {
    Step step();
    Class<P> payloadType();
    Map<String, Object> apply(LoanApplication app, P payload);   // returns minimal process variables (no PII dump)
}

@Component
public class StepHandlerRegistry {
    private final Map<Step, StepHandler<?>> handlers;
    StepHandlerRegistry(List<StepHandler<?>> beans) {
        var m = new EnumMap<Step, StepHandler<?>>(Step.class);
        for (var h : beans) if (m.putIfAbsent(h.step(), h) != null) throw new IllegalStateException("Duplicate " + h.step());
        var missing = EnumSet.allOf(Step.class); missing.removeAll(m.keySet());
        if (!missing.isEmpty()) throw new IllegalStateException("No StepHandler for " + missing);   // fail fast
        this.handlers = Collections.unmodifiableMap(m);
    }
    public Class<? extends StepPayload> payloadType(Step s) { return handlers.get(s).payloadType(); }
    public Map<String, Object> dispatch(Step s, StepPayload p, LoanApplication app) { return invoke(handlers.get(s), p, app); }
    private static <P extends StepPayload> Map<String, Object> invoke(StepHandler<P> h, StepPayload p, LoanApplication app) {
        return h.apply(app, h.payloadType().cast(p));   // one checked cast, no heap pollution
    }
}

@Service
public class LoanWorkflowService {
    // repo (JPA, @Version long version), idempotency, audit, registry, events (ApplicationEventPublisher)
    @Transactional
    public StepResult apply(WorkflowCommand cmd) {
        var prior = idempotency.find(cmd.scope(), cmd.idempotencyKey());
        if (prior.isPresent()) return prior.get().replayOrReject(cmd.fingerprint());      // 422 on mismatch
        LoanApplication app = repo.findById(cmd.applicationId())
                .orElseThrow(() -> new ApplicationNotFoundException(cmd.applicationId()));  // 404
        if (app.getVersion() != cmd.expectedVersion())
            throw new VersionMismatchException(cmd.expectedVersion(), app.getVersion());     // 412
        Set<Step> allowed = TransitionTable.allowed(app.getStatus());
        if (!allowed.contains(cmd.step())) throw new StepNotAllowedException(app, allowed); // 409
        Map<String, Object> vars = registry.dispatch(cmd.step(), cmd.payload(), app);
        app.transitionTo(TransitionTable.next(app.getStatus(), cmd.step()));
        audit.save(AuditEntry.of(app, cmd));
        events.publishEvent(new LoanStepCompleted(UUID.randomUUID(), app.getId(), cmd.step(), vars, Instant.now())); // outbox row
        repo.saveAndFlush(app);                        // races -> OptimisticLockingFailureException -> 412
        var result = StepResult.of(app, TransitionTable.allowed(app.getStatus()));
        idempotency.save(cmd, result);                 // unique (scope, key); concurrent duplicate -> 409
        return result;
    }
}
```

**[Official]** Spring Modulith เขียน event publication log "as part of the original business transaction" และ mark completed เมื่อ listener สำเร็จ ถ้า listener ล้มจะค้างเป็น incomplete ([Spring Modulith Events](https://docs.spring.io/spring-modulith/reference/events.html)) **[Official]** สำหรับ race ระหว่างการเทียบ `If-Match` กับตอน flush exception ที่ได้คือ `ObjectOptimisticLockingFailureException` ซึ่งอยู่ใต้ `OptimisticLockingFailureException` ([Javadoc](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/orm/ObjectOptimisticLockingFailureException.html)) ให้ handle ที่ parent เพราะยังไม่ยืนยันว่า Spring Data 2026.0 แปลง exception ของ Hibernate 7 เป็น subclass ตัวไหน

### Outbox relay และ Camunda 8.10 adapter

```java
// ILLUSTRATIVE – API names checked against camunda-client-java 8.10.0-alpha3 javadoc and 8.8.3 bytecode
@Component
public class LoanProcessGateway {
    private final CamundaClient client;   // injected by camunda-spring-boot-starter
    private final Duration ttl;           // e.g. PT10M

    public long publishStep(Step step, String applicationId, String eventId, Map<String, Object> vars) {
        return client.newPublishMessageCommand()
                .messageName(step.messageName())
                .correlationKey(applicationId)
                .messageId(eventId)          // rejected while a buffered message has same name+key+id
                .timeToLive(ttl)             // buffered: process may not be waiting yet
                .variables(vars)
                .send().join().getMessageKey();
    }
    public long start(String applicationId, Map<String, Object> vars) {
        return client.newPublishMessageCommand()
                .messageName("loan.application.started").correlationKey(applicationId)
                .businessId(applicationId)   // 8.10+: extra filter on top of name + correlationKey
                .messageId("start-" + applicationId).timeToLive(ttl).variables(vars)
                .send().join().getMessageKey();
    }
}

@Component
class LoanStepCamundaRelay {
    private final LoanProcessGateway gateway;
    LoanStepCamundaRelay(LoanProcessGateway gateway) { this.gateway = gateway; }

    @ApplicationModuleListener   // shortcut for @Async @Transactional(REQUIRES_NEW) @TransactionalEventListener (after commit)
    void on(LoanStepCompleted e) {
        gateway.publishStep(e.step(), e.applicationId().toString(), e.eventId().toString(), e.variables());
    }
}
```

**[Official]** การ publish เป็น "fire-and-forget" และถูก buffer ตาม TTL ส่วน correlate "does not support message buffering" แต่คืน key ของ process instance ที่ correlate ได้ ถ้ามี buffered message ที่ name, correlation key และ message ID ตรงกัน message ใหม่จะถูกปฏิเสธ ([Camunda 8 Messages](https://docs.camunda.io/docs/components/concepts/messages/)) `businessId` ใน 8.10 เป็น "an additional filter constraint on top of the message name and correlation key" ใช้กับ event ที่ไม่ใช่ start ได้ แต่ต้องมี correlation key ด้วยเสมอ เพราะ "Business ID alone is not sufficient to correlate to a non-start subscription" ([Camunda 8 Messages](https://docs.camunda.io/docs/components/concepts/messages/)) **[Official]** `@ApplicationModuleListener` เป็น "a shortcut" ของชุด `@Async @Transactional(propagation = REQUIRES_NEW) @TransactionalEventListener` ที่หน้าเอกสารแสดงไว้ก่อนหน้า (เอกสารไม่ได้เขียนว่าเทียบเท่ากันทุกประการ) การ republish ตอน restart "can be enabled" ผ่าน `spring.modulith.events.republish-outstanding-events-on-restart` ([Spring Modulith Events](https://docs.spring.io/spring-modulith/reference/events.html)) ส่วนการส่งซ้ำด้วยมือใช้ `IncompleteEventPublications.resubmitIncompletePublications(ResubmissionOptions)` (ตั้งแต่ 2.0) หรือ `FailedEventPublications.resubmit(ResubmissionOptions)` สำหรับ entry ที่ FAILED ([Spring Modulith Events](https://docs.spring.io/spring-modulith/reference/events.html#publication-registry.managing-publications)) **[Inference]** ใช้ publish + `messageId` = event id ของ outbox ในเส้นทาง async ส่วน correlate ใช้เฉพาะเมื่อ HTTP call ต้องรู้ทันทีว่ามี process รอรับอยู่ ถ้า BPMN ใช้ user task แทน message catch event adapter ตัวนี้จะเปลี่ยนไปเรียก `POST /v2/user-tasks/{userTaskKey}/completion` ซึ่งคืน **409** เมื่อ task อยู่ใน state ที่ไม่ถูกต้อง ([Camunda: Complete user task](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/specifications/complete-user-task/)) และต้องแปลงเป็น problem type ของ API เอง ไม่ส่งต่อ error ดิบของ engine ทั้งหมดนี้ไม่เปลี่ยนเลยไม่ว่าจะเลือก A หรือ B

### ข้อตกลงเรื่อง error และลำดับการตรวจ

```java
// ILLUSTRATIVE – one advice for both options; Boot's ProblemDetailsExceptionHandler backs off
// because it is @ConditionalOnMissingBean(ResponseEntityExceptionHandler.class) (javap, Boot 4.1.3)
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @Override   // @Valid failures -> errors[{pointer, detail}]
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest req) {
        ProblemDetail pd = ex.getBody();
        pd.setType(URI.create("https://api.example.com/problems/validation-failed"));
        pd.setTitle("Request body is invalid");
        pd.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> Map.of("pointer", Pointers.fromField(fe.getField()),   // data.items[0] -> /data/items/0
                                  "detail", String.valueOf(fe.getDefaultMessage())))
                .toList());
        return handleExceptionInternal(ex, pd, headers, status, req);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail race(OptimisticLockingFailureException ex) {
        var pd = ProblemDetail.forStatusAndDetail(HttpStatus.PRECONDITION_FAILED,
                "Application was modified concurrently; GET it and retry with the new ETag");
        pd.setType(URI.create("https://api.example.com/problems/stale-etag"));
        return pd;
    }
    // StepNotAllowedException(409), VersionMismatchException(412), PreconditionRequiredException(428),
    // ApplicationNotFoundException(404), UnknownStepException(404, A only), IdempotencyKeyReusedException(422)
    // all extend ErrorResponseException, so ResponseEntityExceptionHandler renders them as problem+json
}

// Enforce 428 BEFORE body binding (interceptors run before argument resolution)
class RequireIfMatchInterceptor implements HandlerInterceptor {
    @Override public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        boolean unsafe = !"GET".equals(req.getMethod()) && !"HEAD".equals(req.getMethod());
        if (unsafe && req.getHeader(HttpHeaders.IF_MATCH) == null) throw new PreconditionRequiredException();
        return true;
    }
}
// registry.addInterceptor(new RequireIfMatchInterceptor()).addPathPatterns("/loan-applications/*/**");
```

**[Measured]** Boot 4.1.3 มี `ProblemDetailsExceptionHandler` ที่เป็น `@ConditionalOnBooleanProperty("spring.mvc.problemdetails.enabled")`, `@ConditionalOnMissingBean(ResponseEntityExceptionHandler.class)` และ `@Order(0)` advice ที่ extend `ResponseEntityExceptionHandler` เองจึงเข้าแทนที่ได้ **[Measured]** `WebRequest.checkNotModified("\"7\"")` บน PUT ให้ 200 เมื่อ `If-Match: "7"`, ให้ **412 body ว่าง** เมื่อ `If-Match: "6"` และให้ **200** เมื่อไม่ส่ง header เลย ตัวช่วยในตัวจึง "บังคับ" header ไม่ได้และไม่มี problem+json นี่คือเหตุผลที่ต้องมี interceptor และ `VersionMismatchException` ของเราเอง **[Official]** If-Match ใช้ strong comparison ([RFC 9110 §13.1.1](https://www.rfc-editor.org/rfc/rfc9110.html#section-13.1.1)) และ 428 มีไว้กัน "lost update" ([RFC 6585 §3](https://www.rfc-editor.org/rfc/rfc6585.html#section-3)) **[Measured]** ใน spring-web 7.0.11 `HttpStatus.UNPROCESSABLE_ENTITY` ถูก deprecate แล้ว ถ้าจะใช้ 422 ให้ใช้ `UNPROCESSABLE_CONTENT` **[Inference]** การโยน exception จาก `preHandle` ให้ advice รับต่อเป็นพฤติกรรมมาตรฐานของ `DispatcherServlet` แต่ยังไม่ได้วัดในชุดทดลอง

**[Inference] ลำดับการตรวจที่แนะนำ** ซึ่งต้องเขียนลงใน contract ด้วย คือ 401/403 จาก filter ก่อน แล้ว 428 จาก interceptor แล้ว 404 step ที่ไม่รู้จัก (A) แล้ว 400 จาก binding/validation แล้ว 403 ต่อ action (B เท่านั้น) แล้ว 404 application แล้ว 412 แล้ว 409 แล้ว 422 จาก business rule ลำดับ 400 กับ 412 สลับกันได้ ทั้งสองแบบมีเหตุผลรองรับ ขอแค่ให้ระบุไว้

| กรณี | A | B | หลักฐาน |
|---|---|---|---|
| step/action ที่ไม่รู้จัก | **404** (URI ชี้ resource ที่ไม่มี) | **400** (body ผิด `oneOf`) | [Official] [RFC 9110 §15.5.5](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.5), [OAS §4.8.25.4](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object); การเลือกเป็น [Inference] |
| body ไม่ตรง step | 400 `step-mismatch` (เฉพาะ A-(i)); A-(ii) กลายเป็น validation 400 | กลายเป็น validation 400 ของ `data` | [Inference] |
| field ไม่ผ่าน | 400 + `errors[]` (pointer `/monthlyIncome`) | 400 + `errors[]` (pointer `/data/monthlyIncome`) | [Official] [Zalando #109](https://opensource.zalando.com/restful-api-guidelines/#109); [Measured] E4 |
| ทำไม่ได้ใน state ปัจจุบัน | 409 | 409 | [Official] [RFC 9110 §15.5.10](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.10) |
| `If-Match` เก่า | 412 | 412 | [Official] [RFC 9110 §15.5.13](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.13) |
| ไม่มี `If-Match` | 428 | 428 | [Official] [RFC 6585 §3](https://www.rfc-editor.org/rfc/rfc6585.html#section-3) |
| schema ผ่านแต่ผิดกฎธุรกิจ | 422 | 422 | [Official] [RFC 9110 §15.5.21](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.5.21) |

**[Official] จุดที่แหล่งขัดกัน:** precedent ใช้ status ต่างกันสำหรับ "transition ที่ทำไม่ได้" Camunda ใช้ 409 ([Complete user task](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/specifications/complete-user-task/)) Jira ใช้ 400 ([Jira OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)) AWS Step Functions ใช้ 400 ([SendTaskSuccess](https://docs.aws.amazon.com/step-functions/latest/apireference/API_SendTaskSuccess.html)) GitHub merge ใช้ 405 เมื่อ merge ไม่ได้ และ 409 เมื่อ `sha` ไม่ตรง ([GitHub REST: Pulls](https://docs.github.com/en/rest/pulls/pulls?apiVersion=2022-11-28#merge-a-pull-request)) ส่วน Zalando ใช้ 412 กับ `If-Match` ที่ไม่ตรง แต่ตัวอย่างใช้ 409 กับ version conflict ([Zalando #182](https://opensource.zalando.com/restful-api-guidelines/#182)) รายงานนี้เลือก 409 = state ไม่ถูก และ 412 = version ไม่ตรง

---

## Option A: step อยู่ใน path ไล่ทีละชั้น

### Contract: ประกาศ path คงที่ทีละ step แต่ server ใช้ handler เดียว

**[Official]** OpenAPI 3.1.1 ผูกค่า path parameter เข้ากับ schema ของ body ไม่ได้ เพราะ `propertyName` ของ discriminator คือ "The name of the property **in the payload**" และ discriminator "MUST NOT change the validation outcome" ([OAS 3.1.1 §4.8.25](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)) แต่ spec ยอมให้มี path คงที่หลายตัวที่ไม่ชนกัน และ "concrete (non-templated) paths would be matched before their templated counterparts" ([OAS 3.1.1 §4.8.8](https://spec.openapis.org/oas/v3.1.1.html#paths-object)) **[Inference]** A จึงเขียน contract ได้สามแบบ แบบ A-(ii) ประกาศ path item ต่อ step (แนะนำ) แบบ A-(i) ใช้ `{step}` + `oneOf` + property `stepType` ซ้ำใน body ให้ server เทียบเอง และแบบ A-(iii) ใช้ `if/then` ซึ่งยังมองไม่เห็น `{step}` และ generator ส่วนใหญ่ไม่ได้ model ไว้ A-(ii) ให้ codegen ได้ method แบบมี type ต่อ step (`putIncomeStep(Income)`) โดยไม่มี `oneOf` เลย

```yaml
# ILLUSTRATIVE – Option A-(ii): one concrete path item per data step
paths:
  /loan-applications/{id}/steps/personal-info:
    parameters: [ { $ref: '#/components/parameters/ApplicationId' }, { $ref: '#/components/parameters/IfMatch' },
                  { $ref: '#/components/parameters/IdempotencyKey' } ]
    put:
      operationId: putPersonalInfoStep
      requestBody: { required: true, content: { application/json: { schema: { $ref: '#/components/schemas/PersonalInfo' } } } }
      responses: &stepResponses
        '200': { $ref: '#/components/responses/ApplicationOk' }
        '400': { $ref: '#/components/responses/BadRequest' }
        '404': { $ref: '#/components/responses/NotFound' }
        '409': { $ref: '#/components/responses/Conflict' }
        '412': { $ref: '#/components/responses/PreconditionFailed' }
        '422': { $ref: '#/components/responses/Unprocessable' }
        '428': { $ref: '#/components/responses/PreconditionRequired' }
  /loan-applications/{id}/steps/income:
    parameters: [ { $ref: '#/components/parameters/ApplicationId' }, { $ref: '#/components/parameters/IfMatch' },
                  { $ref: '#/components/parameters/IdempotencyKey' } ]
    put:
      operationId: putIncomeStep
      requestBody: { required: true, content: { application/json: { schema: { $ref: '#/components/schemas/Income' } } } }
      responses: *stepResponses        # inline if your tooling rejects YAML anchors
  /loan-applications/{id}/steps/documents:
    # same shape, schema Documents, operationId putDocumentsStep
  /loan-applications/{id}/confirmation:
    post:
      operationId: confirmApplication
      requestBody: { required: true, content: { application/json: { schema: { $ref: '#/components/schemas/ConfirmData' } } } }
      responses: *stepResponses
  /loan-applications/{id}/cancellation:
    post:
      operationId: cancelApplication
      requestBody: { required: true, content: { application/json: { schema: { $ref: '#/components/schemas/CancelData' } } } }
      responses: *stepResponses
```

```yaml
# ILLUSTRATIVE – Option A-(i): templated {step}; coupling lives only in prose + server code
  /loan-applications/{id}/steps/{step}:
    parameters:
      - $ref: '#/components/parameters/ApplicationId'
      - { name: step, in: path, required: true, schema: { type: string, enum: [personal-info, income, documents] } }
      - $ref: '#/components/parameters/IfMatch'
    put:
      operationId: putStep
      description: body.stepType MUST equal {step}; mismatch -> 400 problem type step-mismatch.
      requestBody:
        content:
          application/json:
            schema:
              oneOf: [ { $ref: '#/components/schemas/IncomeStepBody' }, { $ref: '#/components/schemas/DocumentsStepBody' } ]
              discriminator: { propertyName: stepType, mapping: { income: '#/components/schemas/IncomeStepBody',
                                                                  documents: '#/components/schemas/DocumentsStepBody' } }
```

**[Inference]** confirm และ cancel ไม่ได้อยู่ใต้ `{step}` เพราะ PUT ถูกนิยามว่า idempotent ([RFC 9110 §9.2.2](https://www.rfc-editor.org/rfc/rfc9110#name-idempotent-methods)) ขณะที่ confirm และ cancel เป็นคำสั่งที่มี side effect ไม่ใช่การแทนที่ state ทาง server ยังส่งเข้า `WorkflowCommand` ตัวเดียวกันด้วย `Step.CONFIRM` และ `Step.CANCEL` ได้ ถ้าทีมอยากให้ทุกอย่างอยู่ใต้ `{step}` จริงๆ `PUT /steps/confirm` ก็ใช้งานได้ แต่ต้องบังคับ `Idempotency-Key` เพื่อให้ retry ปลอดภัย

### ตัวอย่าง HTTP ของ A

ทุกตัวอย่างใช้ application `3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d` ที่ GET ล่าสุดได้ `ETag: "7"`

```http
PUT /loan-applications/3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d/steps/income HTTP/1.1
Content-Type: application/json
If-Match: "7"
Idempotency-Key: 0b8f2c1e-income-try1

{"employmentType":"SALARIED","monthlyIncome":85000,"currency":"THB","employerName":"ACME Co."}

HTTP/1.1 200 OK
Content-Type: application/json
ETag: "8"

{"id":"3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d","status":"IN_PROGRESS","currentStep":"DOCUMENTS",
 "allowedActions":[
   {"action":"SUBMIT_DOCUMENTS","method":"PUT","href":"/loan-applications/3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d/steps/documents"},
   {"action":"SUBMIT_INCOME","method":"PUT","href":"/loan-applications/3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d/steps/income"},
   {"action":"CANCEL","method":"POST","href":"/loan-applications/3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d/cancellation"}]}
```

```http
PUT /loan-applications/3f6c.../steps/documents          (currentStep is still PERSONAL_INFO)
If-Match: "7"

HTTP/1.1 409 Conflict
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/step-not-allowed","title":"Step not allowed in current state",
 "status":409,"detail":"DOCUMENTS cannot be submitted while current step is PERSONAL_INFO.",
 "instance":"/loan-applications/3f6c.../steps/documents",
 "currentStep":"PERSONAL_INFO","allowedActions":["SUBMIT_PERSONAL_INFO","CANCEL"]}
```

```http
PUT /loan-applications/3f6c.../steps/income              (A-(i) only: body says documents)
If-Match: "7"

{"stepType":"documents","documentIds":["5d2b..."]}

HTTP/1.1 400 Bad Request
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/step-mismatch","title":"Body does not match step","status":400,
 "detail":"Path step 'income' but body stepType 'documents'.",
 "errors":[{"pointer":"/stepType","detail":"must equal path segment 'income'"}]}
```

```http
PUT /loan-applications/3f6c.../steps/salary
If-Match: "7"

HTTP/1.1 404 Not Found
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/unknown-step","title":"Unknown step","status":404,
 "detail":"No step 'salary'.","knownSteps":["personal-info","income","documents"]}
```

```http
PUT /loan-applications/3f6c.../steps/income
If-Match: "7"

{"employmentType":"SALARIED","monthlyIncome":-1,"currency":"thb"}

HTTP/1.1 400 Bad Request
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/validation-failed","title":"Request body is invalid","status":400,
 "errors":[{"pointer":"/monthlyIncome","detail":"must be greater than 0"},
           {"pointer":"/currency","detail":"must match \"[A-Z]{3}\""}]}
```

```http
PUT /loan-applications/3f6c.../steps/income              (someone else already moved it to "9")
If-Match: "7"

HTTP/1.1 412 Precondition Failed
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/stale-etag","title":"Application was modified","status":412,
 "detail":"If-Match \"7\" does not match current ETag \"9\". GET the application and retry."}
```

```http
PUT /loan-applications/3f6c.../steps/income              (no If-Match header)

HTTP/1.1 428 Precondition Required
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/if-match-required","title":"If-Match header required","status":428,
 "detail":"Writes to a loan application must be conditional."}
```

**[Inference]** problem ของ step ที่ไม่รู้จักใช้ชื่อ `knownSteps` ไม่ใช่ `allowedSteps` เพื่อไม่ให้สับสนกับ `allowedActions` ที่ขึ้นกับ state

### A ไล่ทีละชั้นจาก client ถึง Camunda

ชั้น client: client สร้าง URL จาก slug ของ step หรือดีกว่านั้นคือใช้ `href` จาก `allowedActions` ที่ server ส่งมา body เป็น payload ล้วนไม่มี envelope ถ้า contract เป็น A-(ii) client ที่ generate มาจะได้ method ต่อ step ที่มี DTO ชัดเจน ไม่ต้องพึ่งการรองรับ `oneOf` ของ generator ซึ่ง openapi-generator 7.28.0 ยังติด ✗ ไว้ทั้ง `spring` และ `typescript-fetch` ([spring](https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/spring.md), [typescript-fetch](https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/typescript-fetch.md)) **[Official]** + **[Inference]**

ชั้น gateway (Apigee): แต่ละ step มี conditional flow ของตัวเองที่เลือกด้วย `proxy.pathsuffix MatchesPath` + `request.verb` ภายในมี `VerifyAccessToken <Scope>` และ Quota ที่ใช้ policy name แยก เพราะ counter ผูกกับชื่อ policy flow สุดท้ายที่ไม่มี condition ทำหน้าที่ตอบ 404 ให้ step ที่ไม่รู้จัก **[Official]** Apigee รัน "the first flow whose condition evaluates to true" เพียง flow เดียวต่อ segment (PreFlow และ PostFlow รันเสมอ) ([Apigee flows](https://docs.cloud.google.com/apigee/docs/api-platform/fundamentals/what-are-flows)) ใน `MatchesPath` เครื่องหมาย `*` จับได้หนึ่ง path element ([Apigee conditions](https://docs.cloud.google.com/apigee/docs/api-platform/fundamentals/flow-variables-and-conditions)) ส่วน `<Scope>` ต้องเป็นค่าคงที่ ("you can't use variables") ผ่านเมื่อ token มี scope ใดหนึ่งในรายการ และถ้า token ไม่มี scope จะได้ `InsufficientScope` 403 ([Apigee OAuthV2](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/oauthv2-policy)) สุดท้าย counter ของ Quota ผูกกับ policy `name` เมื่อไม่ได้ใช้ API product ถ้าใช้ API product โดย default Apigee จะแยก counter ต่อ operation ใน product ([Apigee Quota](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/quota-policy))

```xml
<!-- ILLUSTRATIVE – ProxyEndpoint; explicit flow per step, catch-all last -->
<PreFlow><Request>
  <Step><Name>JTP-LoanBody</Name></Step>        <!-- JSONThreatProtection (element names not verified) -->
  <Step><Name>SA-PerClient</Name></Step>        <!-- SpikeArrest, Identifier=client_id, UseEffectiveCount=true -->
  <Step><Name>EV-StepFromPath</Name></Step>     <!-- no body parsing needed -->
  <Step><Name>DC-LoanStep</Name></Step>
</Request></PreFlow>
<Flows>
  <Flow name="step-personal-info">
    <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/steps/personal-info") and (request.verb = "PUT")</Condition>
    <Request><Step><Name>OAuth-Scope-Apply</Name></Step></Request>
  </Flow>
  <Flow name="step-income">
    <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/steps/income") and (request.verb = "PUT")</Condition>
    <Request><Step><Name>OAuth-Scope-Apply</Name></Step></Request>
  </Flow>
  <Flow name="step-documents">
    <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/steps/documents") and (request.verb = "PUT")</Condition>
    <Request><Step><Name>OAuth-Scope-Documents</Name></Step><Step><Name>Quota-Documents</Name></Step></Request>
  </Flow>
  <Flow name="confirmation">
    <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/confirmation") and (request.verb = "POST")</Condition>
    <Request><Step><Name>OAuth-Scope-Submit</Name></Step><Step><Name>Quota-Confirm</Name></Step></Request>
  </Flow>
  <!-- ... cancellation, GET, POST /loan-applications ... -->
  <Flow name="unknown"><Request><Step><Name>RF-404-UnknownStep</Name></Step></Request></Flow>
</Flows>

<ExtractVariables name="EV-StepFromPath">
  <Source>request</Source>
  <VariablePrefix>loan</VariablePrefix>
  <URIPath><Pattern>/loan-applications/{id}/steps/{step}</Pattern></URIPath>
</ExtractVariables>
<DataCapture name="DC-LoanStep">
  <Capture><DataCollector>dc_loan_step</DataCollector><Collect ref="loan.step"/></Capture>
</DataCapture>
```

**[Inference]** ความเสี่ยงหลักของ A ที่ gateway คือลำดับ flow ถ้าวาง flow แบบกว้าง `/steps/*` ไว้ก่อน มันจะจับ `/steps/documents` ไปด้วย ทำให้ scope และ quota ของ documents ไม่ถูกรันเลย ให้เขียน flow ต่อ step ให้ครบ แล้วปิดท้ายด้วย catch-all ส่วน DataCapture เก็บได้ไม่เกิน 100 ตัวแปร ค่าละไม่เกิน 400 byte ([Apigee DataCapture](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/data-capture-policy)) ซึ่งเพียงพอสำหรับ slug

ชั้น Spring Security: กฎ URL เดียวแบบมี template ใช้ `AuthorizationManager<RequestAuthorizationContext>` ที่อ่าน `{step}` จาก `getVariables()` ได้ก่อนที่ controller จะทำงานหรือ body จะถูก parse **[Official]** `getVariables()` คืน "a map containing key-value pairs representing extracted variable names and variable values" ([RequestAuthorizationContext 7.2.0](https://docs.spring.io/spring-security/reference/api/java/org/springframework/security/web/access/intercept/RequestAuthorizationContext.html)) และ `AuthorizationFilter` "applying only the first match to the request" ([authorize-http-requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html))

```java
// ILLUSTRATIVE – Spring Security 7 servlet; scope table shared with Option B
final class StepScopes {
    static final Map<Step, Set<String>> REQUIRED = new EnumMap<>(Map.of(
            Step.PERSONAL_INFO, Set.of("SCOPE_loan.apply"),
            Step.INCOME,        Set.of("SCOPE_loan.apply"),
            Step.DOCUMENTS,     Set.of("SCOPE_loan.documents"),
            Step.CONFIRM,       Set.of("SCOPE_loan.submit"),
            Step.CANCEL,        Set.of("SCOPE_loan.apply", "ROLE_AGENT")));
    static boolean permits(Authentication a, Step s) {
        return a != null && a.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .anyMatch(REQUIRED.get(s)::contains);
    }
}

final class StepAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {
    @Override   // [unverified] exact Supplier generic in 7.2
    public AuthorizationResult authorize(Supplier<? extends Authentication> auth, RequestAuthorizationContext ctx) {
        Optional<Step> step = Step.fromSlug(ctx.getVariables().get("step"));
        if (step.isEmpty()) return new AuthorizationDecision(auth.get().isAuthenticated()); // let controller answer 404
        return new AuthorizationDecision(StepScopes.permits(auth.get(), step.get()));
    }
}

@Bean
SecurityFilterChain api(HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(a -> a
            .requestMatchers(HttpMethod.PUT, "/loan-applications/{id}/steps/{step}").access(new StepAuthorizationManager())
            .requestMatchers(HttpMethod.POST, "/loan-applications/*/confirmation").hasAuthority("SCOPE_loan.submit")
            .requestMatchers(HttpMethod.POST, "/loan-applications/*/cancellation").hasAnyAuthority("SCOPE_loan.apply", "ROLE_AGENT")
            .requestMatchers(HttpMethod.GET, "/loan-applications/**").hasAuthority("SCOPE_loan.read")
            .requestMatchers(HttpMethod.POST, "/loan-applications").hasAuthority("SCOPE_loan.apply")
            .anyRequest().denyAll())
        .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()));
    return http.build();
}
```

**[Inference] กับดักระหว่าง security กับ status code:** ถ้าเขียนกฎ literal ทีละ step แล้วปิดท้ายด้วย `.anyRequest().denyAll()` ตามที่ docs แนะนำให้ทำเป็น allow list ([authorize-http-requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)) path `/steps/salary` จะได้ **403** จาก filter ไม่ใช่ 404 ตามที่ contract เขียนไว้ ตัวอย่างข้างบนจึงปล่อย step ที่ไม่รู้จักผ่านไปให้ controller ตอบ 404 ถ้าผู้ใช้ authenticated แล้ว วิธีนี้ไม่ทำให้ข้อมูลรั่ว เพราะรายชื่อ step เปิดเผยอยู่ใน contract อยู่แล้ว ถ้าเลือก deny แทนก็ต้องระบุ 403 ไว้ใน contract ด้วย อีกเรื่องที่ต้องรู้คือ CVE-2026-22753 เกี่ยวกับ servlet path ของ string matcher ใน Spring Security 7 เมื่อมี bean `PathPatternRequestMatcher.Builder` ([CVE-2026-22753](https://spring.io/security/cve-2026-22753)) จึงต้อง patch ให้ทัน **[Official]**

ชั้น controller binding: **[Measured]** ตารางด้านล่างคือผลของ `@PathVariable Step step` เมื่อไม่มี converter เพิ่มเติม

| path segment | status | exception |
|---|---|---|
| `DOCUMENTS` | 200 | none |
| `documents` | 400 | `MethodArgumentTypeMismatchException` |
| `personal-info` | 400 | `MethodArgumentTypeMismatchException` |
| `foo` | 400 | `MethodArgumentTypeMismatchException`; problem+json `"detail":"Failed to convert 'step' with value: 'foo'"` |

**[Measured]** เมื่อลงทะเบียน `Converter<String, Step>` ผ่าน `WebMvcConfigurer.addFormatters` แล้ว `personal-info` bind ได้ ส่วน slug ที่ไม่รู้จักยังได้ 400 อยู่ จึงต้อง remap ใน `handleTypeMismatch` อีกขั้น **[Measured]** ถ้ามีทั้ง `@PutMapping(".../steps/{step}")` และ `@PutMapping(".../steps/INCOME")` request ไป `/steps/INCOME` จะถูกส่งไปที่ method แบบคงที่ ตรงกับกฎ specificity ใน docs ([Spring MVC Request Mapping](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-requestmapping.html)) **[Measured]** `@RequestBody JsonNode` ได้ `tools.jackson.databind.node.ObjectNode` (Jackson 3)

```java
// ILLUSTRATIVE – A: one generic handler
final class StepSlugConverter implements Converter<String, Step> {
    public Step convert(String s) {
        return Step.fromSlug(s).orElseThrow(() -> new IllegalArgumentException("Unknown step '" + s + "'"));
    }   // wrapped by Spring into MethodArgumentTypeMismatchException
}

@RestController
@RequestMapping("/loan-applications")
class LoanStepController {
    private static final Set<Step> DATA_STEPS = EnumSet.of(Step.PERSONAL_INFO, Step.INCOME, Step.DOCUMENTS);
    private final LoanWorkflowService workflow;
    private final StepPayloadReader reader;

    @PutMapping(path = "/{id}/steps/{step}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<LoanApplicationView> submit(@PathVariable UUID id,
                                               @PathVariable Step step,          // declared before the body
                                               @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
                                               @RequestHeader("Idempotency-Key") String idemKey,
                                               @RequestBody JsonNode body) {
        if (!DATA_STEPS.contains(step)) throw new UnknownStepException(step.slug());   // confirm/cancel are POST elsewhere
        StepPayload payload = reader.readAndValidate(step, body);
        var view = workflow.apply(WorkflowCommand.of(id, step, payload, ETags.requireVersion(ifMatch), idemKey));
        return ResponseEntity.ok().eTag(ETags.of(view.version())).body(view);
    }
}

// in ApiExceptionHandler: unknown {step} -> 404 instead of Spring's default 400
@Override
protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders h,
                                                    HttpStatusCode s, WebRequest req) {
    if (ex instanceof MethodArgumentTypeMismatchException m && m.getRequiredType() == Step.class) {
        var pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No step '" + m.getValue() + "'.");
        pd.setType(URI.create("https://api.example.com/problems/unknown-step"));
        pd.setProperty("knownSteps", List.of("personal-info", "income", "documents"));
        return handleExceptionInternal(ex, pd, h, HttpStatus.NOT_FOUND, req);
    }
    return super.handleTypeMismatch(ex, h, s, req);
}
```

**[Inference]** มีอีกสองวิธีที่ได้ 404 เหมือนกัน วิธีแรกคือจำกัด pattern ด้วย regex `@PutMapping("/{id}/steps/{step:personal-info|income|documents}")` เพื่อให้ step ที่ไม่รู้จักไม่ match handler ใดเลย วัดแล้วได้ **404** `NoResourceFoundException` ทั้งกับค่าที่ไม่รู้จัก (`foo`) และตัวพิมพ์ใหญ่ (`INCOME`) แต่ detail ที่ได้คือ "No static resource apps/1/rx/foo." ซึ่งเผยว่าไปตกที่ static resource handler จึงควร override `handleNoResourceFoundException` ให้คืน `type` ของ unknown-step แทน **[Measured]** วิธีที่สองคือเขียน method คงที่ต่อ step ที่มี `@Valid @RequestBody IncomePayload` ซึ่งเรียกเข้า pipeline เดียวกัน วิธีนี้ได้ `uri` แยกต่อ step ใน metric ได้ springdoc ที่มี type และได้ `MethodArgumentNotValidException` ตามปกติ ราคาคือ method เล็กๆ ห้าตัว และในทางปฏิบัติก็คือ baseline ที่มี prefix `/steps/` ส่วน `RequestBodyAdvice` ไม่เหมาะกับงานนี้ เพราะ target type ของ `@RequestBody` ถูกกำหนดตายตัวจาก signature ไปแล้ว

ชั้น validation: แปลง `JsonNode` เป็น type ของ step ด้วย `treeToValue` แล้วเรียก `Validator.validate` เอง **[Measured]** ใน jackson-databind 3.1.8 `treeToValue(JsonNode, Class<T>)` declare `throws tools.jackson.core.JacksonException` ซึ่งเป็น unchecked **[Official]** Jackson 3 เปลี่ยนให้ `JacksonException` "now extends `RuntimeException` and NOT `IOException`" และ `ObjectMapper` เป็น immutable ปรับค่าผ่าน `rebuild()` ([Migrating to Jackson 3](https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md)) จึงสร้าง mapper แบบเข้มสำหรับคำสั่งได้โดยไม่กระทบ mapper หลัก

```java
// ILLUSTRATIVE – A: programmatic read + validate
@Component
class StepPayloadReader {
    private final StepHandlerRegistry registry;
    private final JsonMapper strict;      // jsonMapper.rebuild().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build()
    private final Validator validator;    // jakarta.validation.Validator

    StepPayload readAndValidate(Step step, JsonNode body) {
        final StepPayload p;
        try {
            p = strict.treeToValue(body, registry.payloadType(step));
        } catch (JacksonException e) {
            throw new PayloadUnreadableException(Pointers.fromJacksonPath(e.getPath()), e);   // 400, never echo raw message
        }
        var violations = validator.validate(p);
        if (!violations.isEmpty()) throw new PayloadValidationException(violations);       // 400 errors[]
        return p;
    }
}

// in ApiExceptionHandler
@ExceptionHandler(PayloadValidationException.class)
ProblemDetail invalid(PayloadValidationException ex) {
    var pd = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
    pd.setType(URI.create("https://api.example.com/problems/validation-failed"));
    pd.setTitle("Request body is invalid");
    pd.setProperty("errors", ex.violations().stream()
            .map(v -> Map.of("pointer", "/" + v.getPropertyPath().toString().replace('.', '/'), "detail", v.getMessage()))
            .toList());
    return pd;
}
```

**[Measured]** `JacksonException` ใน jackson-core 3.1.8 มี `getPath()` ที่คืน `List<Reference>` พร้อม `getPropertyName()` และ `getIndex()` ข้อมูลนี้พอสำหรับสร้าง `pointer` ของ JSON ที่อ่านไม่ได้

ชั้น use case/transition: controller สร้าง `WorkflowCommand(id, step, payload, expectedVersion, idemKey)` แล้วเรียก `LoanWorkflowService.apply` ตัวเดียวกับที่ใช้ร่วมกัน ส่วน registry, transition table, 404, 412 และ 409 เป็นไปตามแกนกลางทั้งหมด

ชั้น outbox: เหมือนแกนกลางทุกประการ `LoanStepCompleted` ถูกเขียนลงตาราง publication ใน transaction เดียวกับ aggregate

ชั้น Camunda 8: relay publish message ชื่อ `step.messageName()` โดยใช้ correlation key เป็น application id และ `messageId` เป็น event id ไม่มีอะไรเฉพาะ A ในชั้นนี้

### Observability และ idempotency ของ A

**[Official]** low-cardinality key ไปที่ metric เท่านั้น ส่วน high-cardinality "are only contributed to traces" และวิธีปรับคือ extend `DefaultServerRequestObservationConvention` แล้ว override `getLowCardinalityKeyValues` ([Spring Framework Observability](https://docs.spring.io/spring-framework/reference/integration/observability.html)) OTel กำหนดว่า `http.route` "MUST be low-cardinality and include all static path segments" ([OTel HTTP spans](https://opentelemetry.io/docs/specs/semconv/http/http-spans/)) **[Inference]** ห้ามเขียน `uri` หรือ `http.route` ใหม่ให้มี step จริง ให้เพิ่ม key แยกชื่อ `loan.step` และจำกัดค่าด้วย enum เพราะ path variable มาจากผู้โจมตีได้

```java
// ILLUSTRATIVE – A: step from URI template variables (available after handler mapping)
@Component
class LoanStepObservationConvention extends DefaultServerRequestObservationConvention {
    @Override
    public KeyValues getLowCardinalityKeyValues(ServerRequestObservationContext ctx) {
        @SuppressWarnings("unchecked")
        var vars = (Map<String, String>) ctx.getCarrier().getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        String step = Step.fromSlug(vars == null ? null : vars.get("step")).map(Step::slug).orElse("none"); // bounded
        return super.getLowCardinalityKeyValues(ctx).and(KeyValue.of("loan.step", step));
    }
}
```

**[Official]** draft-09 ระบุว่า key "MUST NOT be reused with another request with a different request payload" แต่ให้ resource "define what makes a key unique" ถ้าใช้ key ซ้ำกับ payload ต่างไป SHOULD ตอบ 422 (เฉพาะเมื่อ resource ทำ fingerprint ถ้าไม่ทำจะถือเป็น duplicate) และถ้า retry มาขณะที่ request เดิมยังทำงานอยู่ SHOULD ตอบ 409 ([draft-09](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/)) **[Inference]** ใน A แต่ละ step เป็น target คนละตัว และ PUT ก็เป็น idempotent โดยนิยามอยู่แล้ว แต่ **ควรบังคับ `Idempotency-Key` อยู่ดี** เหตุผลคือ ถ้า request แรกสำเร็จแต่ response หาย แล้ว client retry ด้วย `If-Match: "7"` เดิม จะได้ 412 แทนที่จะได้ response เดิมกลับมา ทั้งที่ข้อมูลถูกบันทึกไปแล้ว scope ของ key คือ `(client_id, application_id, key)` และ fingerprint คือ hash ของ `(step, payload ที่ผ่านการ validate)` โดยใช้ฟังก์ชันเดียวกับ B ในหัวข้อถัดไป

---

## Option B: action อยู่ใน body ไล่ทีละชั้น

### Contract: `oneOf` + `discriminator` บน property ใน payload

**[Official]** B คือกรณีที่ Discriminator Object ถูกออกแบบมาให้ใช้ เพราะค่าที่ใช้แยกประเภทอยู่ใน payload ข้อกำหนดที่เกี่ยวข้องมีดังนี้ เมื่อใช้ `oneOf` ต้อง "all possible schemas MUST be listed explicitly" ถ้าไม่ match schema ใดเลย "validation SHOULD fail" และรูปแบบ `allOf`-parent "is only useful for non-validation use cases" ([OAS 3.1.1 §4.8.25](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)) **ระดับคำใน spec ต่างกัน:** §4.8.25.1 บอกว่า property ที่ `propertyName` ชี้ "SHOULD be required in the payload schema" ส่วน §4.8.24.4.1 (หัวข้อ composition and inheritance) บอกว่า "the `discriminator` field MUST be a required field" ([OAS 3.1.1](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)) ให้ถือตามข้อที่เข้มกว่า **[Inference]** แต่ละ variant ต้องมี `action: {const: ...}` และใส่ `action` ไว้ใน `required` เพราะถ้าไม่มี `const` variant ที่ `data` เป็น optional (CONFIRM กับ CANCEL) อาจ match ได้พร้อมกัน แล้ว `oneOf` จะ fail เพราะ match เกินหนึ่ง รูปแบบ envelope `{action, data}` ให้ `data` ใช้ schema `Income`/`Documents` ชุดเดียวกับ A ได้เลย และกัน discriminator ไม่ให้ไปปนกับ field ทางธุรกิจ

```yaml
# ILLUSTRATIVE – Option B, envelope style
paths:
  /loan-applications/{id}/actions:
    parameters: [ { $ref: '#/components/parameters/ApplicationId' }, { $ref: '#/components/parameters/IfMatch' },
                  { $ref: '#/components/parameters/IdempotencyKey' } ]
    post:
      operationId: performAction
      requestBody:
        required: true
        content:
          application/json:
            schema: { $ref: '#/components/schemas/ApplicationAction' }
      responses:
        '200': { $ref: '#/components/responses/ApplicationOk' }
        '400': { $ref: '#/components/responses/BadRequest' }      # unknown/missing action, schema violation
        '403': { description: Action not permitted for caller }
        '404': { $ref: '#/components/responses/NotFound' }
        '409': { $ref: '#/components/responses/Conflict' }
        '412': { $ref: '#/components/responses/PreconditionFailed' }
        '422': { $ref: '#/components/responses/Unprocessable' }
        '428': { $ref: '#/components/responses/PreconditionRequired' }
components:
  schemas:
    ApplicationAction:
      oneOf:
        - $ref: '#/components/schemas/SubmitPersonalInfoAction'
        - $ref: '#/components/schemas/SubmitIncomeAction'
        - $ref: '#/components/schemas/SubmitDocumentsAction'
        - $ref: '#/components/schemas/ConfirmAction'
        - $ref: '#/components/schemas/CancelAction'
      discriminator:
        propertyName: action
        mapping:
          SUBMIT_PERSONAL_INFO: '#/components/schemas/SubmitPersonalInfoAction'
          SUBMIT_INCOME:        '#/components/schemas/SubmitIncomeAction'
          SUBMIT_DOCUMENTS:     '#/components/schemas/SubmitDocumentsAction'
          CONFIRM:              '#/components/schemas/ConfirmAction'
          CANCEL:               '#/components/schemas/CancelAction'
    SubmitIncomeAction:
      type: object
      required: [action, data]
      properties:
        action: { type: string, const: SUBMIT_INCOME }   # fall back to enum: [SUBMIT_INCOME] if a generator chokes on const
        data: { $ref: '#/components/schemas/Income' }
    ConfirmAction:
      type: object
      required: [action, data]
      properties:
        action: { type: string, const: CONFIRM }
        data: { $ref: '#/components/schemas/ConfirmData' }
    # SubmitPersonalInfoAction / SubmitDocumentsAction / CancelAction follow the same shape
```

**[Official]** ชื่อ action ที่เป็น UPPER_SNAKE_CASE ตรงกับ Zalando #240 ([Zalando #240](https://opensource.zalando.com/restful-api-guidelines/#240)) **[Vendor/Blog]** openapi-generator ฝั่ง Spring มี `useOneOfInterfaces` (default `true`) และ `useSpringBoot4` (default `false`) ส่วน `typescript-fetch` ที่ตั้ง `legacyDiscriminatorBehavior=false` จะ "validates that oneOf and anyOf schemas contain the required discriminator" ([spring](https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/spring.md), [typescript-fetch](https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/typescript-fetch.md)) แต่ release ล่าสุดหลายตัวยังมีการแก้ bug ของ `oneOf`/discriminator อยู่ เช่น v7.26.0 "handle mismatching discriminatorType in oneOf interfaces" และ v7.27.0 "useRecords: oneOf members as records" ([releases](https://github.com/OpenAPITools/openapi-generator/releases)) และ kotlin-server 7.24.0 เคยสร้าง type mapping ของ Jackson ไม่ออกเลย ([#24606](https://github.com/OpenAPITools/openapi-generator/issues/24606)) **[Inference]** ให้ pin เวอร์ชันของ generator และมี contract test ที่ round-trip ทุก variant ถ้าทำแบบ code-first ให้ snapshot `/v3/api-docs` เทียบกับ YAML ที่เขียนมือ เพราะ springdoc เคยมี issue ที่ `@JsonSubTypes` ได้ `allOf` แทน `oneOf` ซึ่งถูกปิดเป็น "invalid" โดยไม่มีการแก้โค้ด ([springdoc #3103](https://github.com/springdoc/springdoc-openapi/issues/3103)) ทั้งที่ docs ปัจจุบันระบุว่า polymorphic converter เปิดเป็น default ([springdoc properties](https://springdoc.org/properties.html))

### ตัวอย่าง HTTP ของ B

```http
POST /loan-applications/3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d/actions HTTP/1.1
Content-Type: application/json
If-Match: "7"
Idempotency-Key: 0b8f2c1e-income-try1

{"action":"SUBMIT_INCOME","data":{"employmentType":"SALARIED","monthlyIncome":85000,"currency":"THB","employerName":"ACME Co."}}

HTTP/1.1 200 OK
Content-Type: application/json
ETag: "8"

{"id":"3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d","status":"IN_PROGRESS","currentStep":"DOCUMENTS",
 "allowedActions":[
   {"action":"SUBMIT_DOCUMENTS","method":"POST","href":"/loan-applications/3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d/actions"},
   {"action":"SUBMIT_INCOME","method":"POST","href":"/loan-applications/3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d/actions"},
   {"action":"CANCEL","method":"POST","href":"/loan-applications/3f6c1a2e-8b1d-4f7a-9c2e-5d4b3a2f1e0d/actions"}]}
```

```http
POST /loan-applications/3f6c.../actions                  (currentStep is still PERSONAL_INFO)
If-Match: "7"

{"action":"SUBMIT_DOCUMENTS","data":{"documentIds":["5d2b..."]}}

HTTP/1.1 409 Conflict
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/step-not-allowed","title":"Step not allowed in current state",
 "status":409,"detail":"SUBMIT_DOCUMENTS is not allowed while current step is PERSONAL_INFO.",
 "currentStep":"PERSONAL_INFO","allowedActions":["SUBMIT_PERSONAL_INFO","CANCEL"]}
```

```http
POST /loan-applications/3f6c.../actions                  (action says INCOME, data is a documents payload)
If-Match: "7"

{"action":"SUBMIT_INCOME","data":{"documentIds":["5d2b..."]}}

HTTP/1.1 400 Bad Request
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/validation-failed","title":"Request body is invalid","status":400,
 "errors":[{"pointer":"/data/employmentType","detail":"must not be null"},
           {"pointer":"/data/monthlyIncome","detail":"must not be null"},
           {"pointer":"/data/currency","detail":"must not be blank"}]}
```

```http
POST /loan-applications/3f6c.../actions
If-Match: "7"

{"action":"SUBMIT_SALARY","data":{}}

HTTP/1.1 400 Bad Request
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/unknown-action","title":"Unknown or missing action","status":400,
 "detail":"Unknown action 'SUBMIT_SALARY'.",
 "knownActions":["SUBMIT_PERSONAL_INFO","SUBMIT_INCOME","SUBMIT_DOCUMENTS","CONFIRM","CANCEL"]}
```

```http
POST /loan-applications/3f6c.../actions
If-Match: "7"

{"action":"SUBMIT_INCOME","data":{"employmentType":"SALARIED","monthlyIncome":-1,"currency":"thb"}}

HTTP/1.1 400 Bad Request
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/validation-failed","title":"Request body is invalid","status":400,
 "errors":[{"pointer":"/data/monthlyIncome","detail":"must be greater than 0"},
           {"pointer":"/data/currency","detail":"must match \"[A-Z]{3}\""}]}
```

```http
POST /loan-applications/3f6c.../actions                  (current ETag is "9")
If-Match: "7"

HTTP/1.1 412 Precondition Failed
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/stale-etag","title":"Application was modified","status":412,
 "detail":"If-Match \"7\" does not match current ETag \"9\". GET the application and retry."}
```

```http
POST /loan-applications/3f6c.../actions                  (no If-Match header)

HTTP/1.1 428 Precondition Required
Content-Type: application/problem+json

{"type":"https://api.example.com/problems/if-match-required","title":"If-Match header required","status":428,
 "detail":"Writes to a loan application must be conditional."}
```

**[Inference]** ใน B ไม่มีข้อผิดพลาดแบบ "body ไม่ตรง path" แต่จะมีกรณีที่ action กับ data ไม่เข้ากันแทน และเนื่องจาก Jackson ไม่สนใจ field ที่ไม่รู้จักโดย default ([Measured] E3) error ที่ได้จะเป็นรายการ field ของ INCOME ที่ขาดไป ไม่ได้บอกตรงๆ ว่า "ส่ง data ของ documents มา" ถ้าต้องการข้อความที่ชัดกว่านี้ ต้องเปิด `FAIL_ON_UNKNOWN_PROPERTIES` ไว้ด้วย

### B ไล่ทีละชั้นจาก client ถึง Camunda

ชั้น client: client สร้าง envelope ที่มี `action` ตัวพิมพ์ใหญ่ตรงตามค่าที่กำหนด แล้ว POST ไปที่ URI เดียวสำหรับทุก action ค่า `href` ใน `allowedActions` จะเหมือนกันทุกตัว สิ่งที่แยก action ได้มีแค่ค่า `action` เท่านั้น ถ้าใช้ client ที่ generate มา ต้องพึ่งการรองรับ union type ของ generator **[Inference]**

ชั้น gateway (Apigee): ต้องมี `ExtractVariables` แบบ `JSONPayload` ใน PreFlow เพื่อดึง `$.action` ก่อน conditional flow ใดๆ จะแยก action ได้ **[Official]** "JSON extraction is performed only when message's `Content-Type` header is `application/json`" และถ้า path ไม่เจอ field "the corresponding variable is not created" ([Apigee ExtractVariables](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/extract-variables-policy))

```xml
<!-- ILLUSTRATIVE – B: body extraction in PreFlow, flow per action, fail-closed catch-all -->
<ExtractVariables name="EV-Action">
  <Source>request</Source>
  <VariablePrefix>loan</VariablePrefix>
  <JSONPayload><Variable name="action"><JSONPath>$.action</JSONPath></Variable></JSONPayload>
  <IgnoreUnresolvedVariables>true</IgnoreUnresolvedVariables>
</ExtractVariables>
<PreFlow><Request>
  <Step><Name>JTP-LoanBody</Name></Step>          <!-- size/depth limits BEFORE parsing -->
  <Step><Name>SA-PerClient</Name></Step>
  <Step><Name>EV-Action</Name>
        <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/actions") and (request.verb = "POST")</Condition></Step>
</Request></PreFlow>
<Flows>
  <Flow name="action-submit-documents">
    <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/actions") and (request.verb = "POST") and (loan.action = "SUBMIT_DOCUMENTS")</Condition>
    <Request><Step><Name>OAuth-Scope-Documents</Name></Step><Step><Name>Quota-Documents</Name></Step></Request>
  </Flow>
  <Flow name="action-confirm">
    <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/actions") and (request.verb = "POST") and (loan.action = "CONFIRM")</Condition>
    <Request><Step><Name>OAuth-Scope-Submit</Name></Step><Step><Name>Quota-Confirm</Name></Step></Request>
  </Flow>
  <!-- ... SUBMIT_PERSONAL_INFO, SUBMIT_INCOME, CANCEL ... -->
  <Flow name="action-missing-or-unknown">   <!-- wrong Content-Type, no action field, or unknown value -->
    <Condition>(proxy.pathsuffix MatchesPath "/loan-applications/*/actions")</Condition>
    <Request><Step><Name>RF-400-UnknownAction</Name></Step></Request>
  </Flow>
</Flows>
```

**[Inference]** ต้นทุนของ B ที่ gateway มีสี่อย่าง อย่างแรกคือ Apigee ต้อง parse body ทุก request จึงต้องวาง threat protection ก่อน extraction อย่างที่สองคือถ้าไม่มี flow catch-all ที่ fail-closed request ที่ไม่ใช่ `application/json` จะข้าม scope ต่อ action ได้ แต่ backend อาจยัง parse body นั้นได้อยู่ อย่างที่สามคือ JSON ที่มี key ซ้ำ เช่น `{"action":"SUBMIT_INCOME","action":"CONFIRM"}` อาจทำให้ JSONPath ของ Apigee กับ Jackson อ่านได้คนละค่า gateway จึงอนุมัติ action หนึ่ง แต่ backend ไปทำอีก action หนึ่ง ยังไม่ได้ยืนยันว่า Apigee และ Jackson จัดการ key ซ้ำอย่างไร ทางแก้คือเปิดการตรวจ duplicate key ใน Jackson และคงการตรวจสิทธิ์ต่อ action ไว้ที่ backend อย่างที่สี่คือ `<Scope>` ใส่ตัวแปรไม่ได้ ([Apigee OAuthV2](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/oauthv2-policy)) จำนวน policy จึงเท่ากับ A แต่มีขั้น extraction เพิ่มมา ถ้าต้องการแค่ analytics DataCapture ดึง `$.action` จาก `JSONPayload` ได้โดยตรง แต่ก็ยังเป็นการอ่าน body อยู่ดี ([Apigee DataCapture](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/data-capture-policy))

ชั้น Spring Security: กฎ URL บอกได้แค่ว่า "เรียก `/actions` ได้หรือไม่" **[Official]** "Spring Security only matches paths. If you want to match query parameters, you will need a custom request matcher" และหน้านั้นไม่พูดถึงการ match ด้วย body เลย ([authorize-http-requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)) การตัดสินใจต่อ action จึงต้องย้ายไปไว้หลัง binding โดยใช้ตาราง `StepScopes` ตัวเดียวกับ A **[Official]** ถ้าใช้ `@PreAuthorize` ต้องมี `@EnableMethodSecurity` เพราะ Boot ไม่ได้เปิด method security ให้เอง และต้องหาชื่อ parameter ให้เจอผ่าน `-parameters` หรือ `@P` ([Method Security](https://docs.spring.io/spring-security/reference/servlet/authorization/method-security.html))

```java
// ILLUSTRATIVE – B: coarse URL rule + explicit per-action check after binding
http.authorizeHttpRequests(a -> a
        .requestMatchers(HttpMethod.POST, "/loan-applications/*/actions")
            .hasAnyAuthority("SCOPE_loan.apply", "SCOPE_loan.documents", "SCOPE_loan.submit", "ROLE_AGENT")
        .requestMatchers(HttpMethod.GET, "/loan-applications/**").hasAuthority("SCOPE_loan.read")
        .requestMatchers(HttpMethod.POST, "/loan-applications").hasAuthority("SCOPE_loan.apply")
        .anyRequest().denyAll());

@Component
class ActionAuthorizer {
    void check(Step step) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (!StepScopes.permits(auth, step))
            throw new AuthorizationDeniedException("Action not permitted: " + step.action(), new AuthorizationDecision(false));
    }   // propagates to ExceptionTranslationFilter -> 403, unless a catch-all advice swallows it
}
```

**[Inference]** เลือกเรียก `check` ตรงๆ แทน `@PreAuthorize` เพราะ unit test ง่ายกว่า ไม่ติดปัญหา self-invocation ของ proxy และใช้ได้กับ action ทุกตัว ข้อควรระวังคือ advice ที่มี `@ExceptionHandler(Exception.class)` แบบรับทุกอย่างจะกลืน `AccessDeniedException` แล้วเปลี่ยนเป็น 500 ได้

ชั้น controller binding: **[Vendor/Blog]** Jackson 3 ตรวจหา subtype จาก `permits` ของ sealed type ได้เองโดยไม่ต้องมี `@JsonSubTypes` (jackson-databind PR #5025 merge เข้า 3.0) ([PR #5025](https://github.com/FasterXML/jackson-databind/pull/5025)) ส่วน annotation ยังอยู่ใน package `com.fasterxml.jackson.annotation` ([Migrating to Jackson 3](https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md)) **[Measured]** ตารางด้านล่างคือผลของรูปแบบ flat polymorphic root `@JsonTypeInfo(use = NAME, include = PROPERTY, property = "action")` บน sealed interface ที่แต่ละ record มี `@JsonTypeName` และ `@Valid @NotNull data`

| body | ผลที่วัดได้ |
|---|---|
| ถูกต้อง โดย `action` อยู่ก่อน | 200 |
| ถูกต้อง โดย `action` อยู่ **ท้ายสุด** | 200 |
| `data.monthlyIncome = -5` | 400 `MethodArgumentNotValidException` ที่ field `data.monthlyIncome` (`@Valid` validate subtype ตอน runtime) |
| `"action":"submit_income"` | 400 `Could not resolve type id 'submit_income' … known type ids = [CONFIRM, SUBMIT_INCOME]` แปลว่า type id เป็น **case-sensitive** |
| ไม่มี `action` | 400 `missing type id property 'action'` |
| sealed type ไม่มี `@JsonTypeName` | id default เป็น **simple class name** (`NnA`) ซึ่งจะทำให้ชื่อ class ของ Java หลุดไปเป็น contract |

**[Measured]** ถ้าเปิด problem details ไว้ error สองแบบแรกจะออกมาแค่ `"detail":"Failed to read request"` และ validation failure ออกมาเป็น `"detail":"Invalid request content."` โดยไม่มีรายการ field ต้อง override handler เองถึงจะได้ `errors[]` **[Measured]** รูปแบบ envelope ที่ใส่ `EXTERNAL_PROPERTY` บน field `data` ก็ทำงานได้เช่นกัน (bind `action` เป็น String ได้ด้วย สลับลำดับ property ได้ และ cascade validation ได้) แต่ต้องมี `@JsonSubTypes` ที่ผูกชื่อ action เข้ากับ class ของ payload ซึ่งเท่ากับเอาชื่อของ Option B ไปฝังไว้ใน DTO ที่ใช้ร่วมกัน **ข้อขัดแย้งระหว่าง notes:** ตัวอย่างหนึ่งใช้ `EXISTING_PROPERTY` + `visible = true` + record component `action` แบบนั้นยังไม่ได้ทดสอบ **[unverified]** รายงานนี้จึงแนะนำรูปแบบ `PROPERTY` ที่วัดผลแล้ว

```java
// ILLUSTRATIVE – B: shape verified in experiment E4 (Boot 4.1.3, Jackson 3.1.8)
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "action")
public sealed interface ActionCommand
        permits ActionCommand.SubmitPersonalInfo, ActionCommand.SubmitIncome, ActionCommand.SubmitDocuments,
                ActionCommand.Confirm, ActionCommand.Cancel {
    @JsonIgnore Step step();              // @JsonIgnore guards audit serialization ([unverified] whether needed)
    @JsonIgnore StepPayload payload();

    @JsonTypeName("SUBMIT_PERSONAL_INFO")
    record SubmitPersonalInfo(@Valid @NotNull PersonalInfoPayload data) implements ActionCommand {
        public Step step() { return Step.PERSONAL_INFO; } public StepPayload payload() { return data; } }
    @JsonTypeName("SUBMIT_INCOME")
    record SubmitIncome(@Valid @NotNull IncomePayload data) implements ActionCommand {
        public Step step() { return Step.INCOME; } public StepPayload payload() { return data; } }
    @JsonTypeName("SUBMIT_DOCUMENTS")
    record SubmitDocuments(@Valid @NotNull DocumentsPayload data) implements ActionCommand {
        public Step step() { return Step.DOCUMENTS; } public StepPayload payload() { return data; } }
    @JsonTypeName("CONFIRM")
    record Confirm(@Valid @NotNull ConfirmPayload data) implements ActionCommand {
        public Step step() { return Step.CONFIRM; } public StepPayload payload() { return data; } }
    @JsonTypeName("CANCEL")
    record Cancel(@Valid @NotNull CancelPayload data) implements ActionCommand {
        public Step step() { return Step.CANCEL; } public StepPayload payload() { return data; } }
}

@RestController
@RequestMapping("/loan-applications")
class LoanActionController {
    private final LoanWorkflowService workflow;
    private final ActionAuthorizer authz;

    @PostMapping(path = "/{id}/actions", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<LoanApplicationView> act(@PathVariable UUID id,
                                            @RequestHeader(HttpHeaders.IF_MATCH) String ifMatch,
                                            @RequestHeader("Idempotency-Key") String idemKey,
                                            @Valid @RequestBody ActionCommand cmd,
                                            HttpServletRequest request) {
        Step step = switch (cmd) {                 // exhaustive over the sealed hierarchy: a new action breaks compilation here
            case ActionCommand.SubmitPersonalInfo c -> Step.PERSONAL_INFO;
            case ActionCommand.SubmitIncome c       -> Step.INCOME;
            case ActionCommand.SubmitDocuments c    -> Step.DOCUMENTS;
            case ActionCommand.Confirm c            -> Step.CONFIRM;
            case ActionCommand.Cancel c             -> Step.CANCEL;
        };
        request.setAttribute(LoanAttributes.STEP, step);   // for metrics/MDC (only known after binding)
        authz.check(step);                                 // 403 per action
        var view = workflow.apply(WorkflowCommand.of(id, step, cmd.payload(), ETags.requireVersion(ifMatch), idemKey));
        return ResponseEntity.ok().eTag(ETags.of(view.version())).body(view);
    }
}
```

ชั้น validation: `@Valid` บน `@RequestBody ActionCommand` cascade ลงไปถึง `data` ได้ และ field path ที่ได้คือ `data.monthlyIncome` ซึ่ง `Pointers.fromField` แปลงเป็น `/data/monthlyIncome` (ใช้ handler `handleMethodArgumentNotValid` ตัวเดียวกับแกนกลาง) **[Measured]** action ที่ไม่รู้จักหรือไม่มีจะกลายเป็น `HttpMessageNotReadableException` ที่มี cause เป็น `tools.jackson.databind.exc.InvalidTypeIdException` ซึ่งมี `getTypeId()` และ `getBaseType()`

```java
// ILLUSTRATIVE – in ApiExceptionHandler: unknown/missing action -> 400 unknown-action; other parse errors -> pointer only
@Override
protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex, HttpHeaders h,
                                                              HttpStatusCode s, WebRequest req) {
    var pd = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
    if (ex.getCause() instanceof InvalidTypeIdException tid) {
        pd.setType(URI.create("https://api.example.com/problems/unknown-action"));
        pd.setTitle("Unknown or missing action");
        pd.setDetail(tid.getTypeId() == null ? "Property 'action' is required." : "Unknown action '" + tid.getTypeId() + "'.");
        pd.setProperty("knownActions", Arrays.stream(Step.values()).map(Step::action).toList());  // never echo Jackson's list
    } else if (ex.getCause() instanceof JacksonException je) {
        pd.setType(URI.create("https://api.example.com/problems/malformed-body"));
        pd.setDetail("Malformed request body");
        pd.setProperty("pointer", Pointers.fromJacksonPath(je.getPath()));
    }
    return handleExceptionInternal(ex, pd, h, HttpStatus.BAD_REQUEST, req);
}
```

ชั้น use case/transition: เหมือน A ทุกประการ ต่างกันแค่ `Step` มาจาก sealed type ที่ bind จาก body แทนที่จะมาจาก path และลำดับการตรวจ: ใน B การตรวจ 403 ต่อ action จะเกิด **หลัง** 400 ของ binding เสมอ request ที่ไม่มีสิทธิ์แต่ส่ง body ผิด schema จึงได้ 400 แทน 403 ข้อนี้ต้องเขียนไว้ใน contract **[Inference]**

ชั้น outbox: เหมือนแกนกลางทุกประการ

ชั้น Camunda 8: เหมือนแกนกลางทุกประการ **[Inference]** สิ่งที่ล่อใจใน B คือการส่ง `action` string ต่อไปเป็นชื่อ message ตรงๆ (`"SUBMIT_INCOME"` ไปเป็น BPMN message name) อย่าทำ เพราะชื่อ action จะไปผูกกับ BPMN ทำให้การ refactor process กลายเป็น breaking change ของ API ให้ map ผ่าน `Step.messageName()` เสมอ

### Observability และ idempotency ของ B

```java
// ILLUSTRATIVE – B: step is only known after binding, so the controller hands it over via a request attribute
@Component
class LoanActionObservationConvention extends DefaultServerRequestObservationConvention {
    @Override
    public KeyValues getLowCardinalityKeyValues(ServerRequestObservationContext ctx) {
        Object s = ctx.getCarrier().getAttribute(LoanAttributes.STEP);
        String action = s instanceof Step step ? step.action() : "none";   // 400/413/415 before binding -> "none"
        return super.getLowCardinalityKeyValues(ctx).and(KeyValue.of("loan.action", action));
    }
}
```

**[Inference]** ใน B request ที่ถูกปฏิเสธก่อน deserialize (400 JSON เสีย, 415 Content-Type ผิด, 413 body ใหญ่เกิน) จะถูกบันทึกเป็น `loan.action=none` dashboard error rate ต่อ action จึงนับ error ต่ำกว่าความจริง MDC ก็มีปัญหาเดียวกัน คือใส่ action ได้หลัง binding เท่านั้น access log ของ Apigee, load balancer และ Tomcat เห็นแค่ `POST /actions` ตาราง audit จึงต้องเก็บ `action` ไว้แยกเป็นคอลัมน์ เพราะสร้างกลับจาก access log ไม่ได้

```java
// ILLUSTRATIVE – one fingerprint function for A and B: hash of (step, validated typed payload)
static String fingerprint(Step step, StepPayload payload, JsonMapper mapper) {
    var md = MessageDigest.getInstance("SHA-256");          // wrap NoSuchAlgorithmException in real code
    md.update(step.name().getBytes(StandardCharsets.UTF_8));
    md.update((byte) 0);
    md.update(mapper.writeValueAsBytes(payload));            // records: component order ([unverified] stable in Jackson 3)
    return HexFormat.of().formatHex(md.digest());
}
// store key: (client_id, application_id, Idempotency-Key) UNIQUE; columns: fingerprint, response_json, status
// same key + same fingerprint -> replay; different fingerprint -> 422; concurrent in-flight -> 409
```

**[Inference]** ใน B ทุก action เป็น POST ไปที่ URI เดียวกัน ถ้า scope ของ key ผูกกับ path อย่างเดียว หรือ fingerprint ครอบแค่ `data` key ที่ client ใช้ซ้ำโดยผิดพลาดระหว่าง `SUBMIT_INCOME` กับ `CONFIRM` จะได้ response ของ INCOME กลับไปเงียบๆ และ application จะไม่ถูก confirm เลย draft-09 ยอมให้ผลแบบนี้เกิดได้ถ้าไม่ทำ fingerprint ([draft-09](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/)) ถ้าใช้ fingerprint จาก `(step, typed payload)` หลัง binding เหมือนกันทั้งสอง option **ความเสี่ยงด้าน idempotency ของ A และ B จะเท่ากัน** B อันตรายกว่าก็ต่อเมื่อทำแบบผิวเผินเท่านั้น ส่วน Apigee ไม่มีที่เก็บ idempotency key ในตัวตาม docs ที่อ่าน งานนี้จึงอยู่ที่ backend ทั้งหมด

---

## Precedent จาก API จริง: API ธุรกิจใช้ path ต่อ action ส่วน engine ใช้ body

**[Official] Jira คือตัวอย่าง Option B ที่ชัดที่สุด** และยังแสดงจุดอ่อนของ B ให้เห็นด้วย `GET /rest/api/3/issue/{issueIdOrKey}/transitions` "Returns either all transitions or a transition that can be performed by the user on an issue, based on the issue's status" และ `expand=transitions.fields` คืน metadata ของ field ต่อ transition เพื่อ "populate the `fields` and `update` fields" ของ POST ส่วน `POST .../transitions` รับ body `IssueUpdateDetails` ซึ่งเป็น schema เดียวกับที่ใช้ create และ edit และคืน **400** รวมกันหมดสำหรับกรณี "no transition is specified", ไม่มีสิทธิ์, ส่ง field ที่ไม่อยู่บน transition screen หรือ "invalid for any other reason" ส่วน 409 ใช้กับ "conflicting update" ([Jira Cloud OpenAPI v3](https://developer.atlassian.com/cloud/jira/platform/swagger-v3.v3.json)) **[Vendor/Blog]** ผู้ใช้บ่นว่า discovery ไม่บอก field ที่ workflow validator บังคับ ([JRACLOUD-41682](https://jira.atlassian.com/browse/JRACLOUD-41682), [Community](https://community.atlassian.com/t5/Jira-questions/Get-Required-mandatory-transition-fields-using-REST-API/qaq-p/594308)) และเจอ 400 "Transition id is not valid for this issue" เพราะ id ผูกกับ status ปัจจุบัน ([Community](https://community.atlassian.com/forums/Jira-questions/Rest-API-says-Transition-id-is-not-valid-for-this-issue-but-I/qaq-p/2158194)) **[Inference]** B ใช้ได้ดีกับ Jira เพราะ transition เป็นข้อมูลที่ admin ตั้งเอง ไม่ใช่ contract ที่ทีม API ถือ API ธุรกิจที่รู้ชุด step ตายตัวไม่มีข้อจำกัดแบบนี้

**[Official] Kubernetes subresource คือแบบ A ที่ใช้ชื่อคงที่** `/status` แยกออกมาเพราะ "Types with both spec and status stanzas can (and usually should) have distinct authorization scopes for them" และแยก endpoint เพื่อให้ "different rules to be applied to the update" ([K8s API conventions](https://github.com/kubernetes/community/blob/master/contributors/devel/sig-architecture/api-conventions.md)) CSR approval ต้องมีสิทธิ์ `update` บน `certificatesigningrequests/approval` ส่วนการ sign ต้องมีสิทธิ์บน `/status` ([Kubernetes CSR](https://kubernetes.io/docs/reference/access-authn-authz/certificate-signing-requests/)) และ Kubernetes เลิกใช้ `phase` แบบ state machine แล้วหันไปใช้ conditions ("Phase was essentially a state-machine enumeration field, that contradicted system-design principles") **[Inference]** นี่คือหลักฐานที่หนักที่สุดว่า "step ต่างกันก็ควรเป็น path ต่างกัน เพราะสิทธิ์ต่างกัน" แต่ Kubernetes ไม่เคยใช้ segment ที่เป็นตัวแปร มันใกล้ baseline มากกว่า A

**[Official] Azure และ Google ใช้ URL หนึ่งตัวต่อ action** Azure ใช้รูปแบบ `.../<resource-id>:<action>` แนะนำให้ "use a POST operation for any action" และห้ามใช้ action เมื่อเรื่องนั้น "could reasonably be defined as one of the standard REST" operation ([Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md#performing-an-action)) ส่วน AIP-136 กำหนดว่า custom method "should only be used for functionality that can not be easily expressed via standard methods" ใช้ `:verb` ที่ตรงกับชื่อ RPC และ path variable ต้องมีแค่ `name` ตัวเดียว ([AIP-136](https://google.aip.dev/136)) Microsoft Graph บอกว่า "APIs SHOULD use resource-based designs with standard HTTP methods rather than operation resources" ([Graph Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/graph/GuidelinesGraph.md)) **[Inference]** ทั้งสามแหล่งมอง step เป็น operation ที่มีชื่อและมี request type ของตัวเอง ซึ่งใกล้ baseline และ A-(ii) ไม่มีแหล่งไหนพูดถึง action segment ที่เป็นตัวแปร หรือ action ที่อยู่ใน body

**[Official] API ของ Camunda 8 เองเป็นแบบ engine-generic** `POST /v2/user-tasks/{userTaskKey}/completion` รับ `variables` ที่ไม่มี type และ `action` ซึ่งเป็น "A custom action value that will be accessible from user task events" โดยมีค่า default เป็น "complete" ([Complete user task](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/specifications/complete-user-task/), [UserTaskCompletionRequest](https://docs.camunda.io/docs/apis-tools/typescript/api-reference/index/type-aliases/UserTaskCompletionRequest/)) ส่วน `POST /v2/messages/correlation` เลือกเป้าหมายด้วย `name` ใน body ([Correlate message](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/specifications/correlate-message/), [MessageCorrelationRequest](https://docs.camunda.io/docs/apis-tools/typescript/api-reference/index/type-aliases/MessageCorrelationRequest/)) **[Inference]** API ของ Camunda คือ Option B ที่ body ไม่มี type เลย ซึ่งเหมาะกับ engine แต่ไม่เหมาะกับ business API นี่คือเหตุผลที่ facade ต้องห่อมันด้วย contract ที่มี type ต่อ step

**[Official] API ธุรกิจเชิงพาณิชย์ใช้ sub-path ต่อ action** Stripe มี `/v1/payment_intents/{id}/confirm`, `/capture`, `/cancel` และมี error code เฉพาะเช่น `payment_intent_unexpected_state` ("The PaymentIntent's state was incompatible with the operation") ([Stripe confirm](https://docs.stripe.com/api/payment_intents/confirm), [Stripe error codes](https://docs.stripe.com/error-codes)) PayPal Orders v2 ใช้ `/authorize` และ `/capture` ([PayPal Orders v2](https://developer.paypal.com/docs/api/orders/v2/)) GitHub ใช้ `PUT .../pulls/{n}/merge` ที่ส่ง `sha` ไปเพื่อทำ optimistic concurrency ([GitHub REST: Pulls](https://docs.github.com/en/rest/pulls/pulls?apiVersion=2022-11-28#merge-a-pull-request)) ฝั่งที่เป็น B คือ AWS Step Functions `SendTaskSuccess` ซึ่งระบุ task ด้วย `taskToken` ที่อยู่ใน body และรับ `output` เป็น JSON string ที่ไม่มี type โดยทุก error คืน 400 ([SendTaskSuccess](https://docs.aws.amazon.com/step-functions/latest/apireference/API_SendTaskSuccess.html)) ส่วน Salesforce Process Approvals (`actionType` ใน body) **ยังไม่ได้ยืนยัน** เพราะหน้าเอกสารตอบ 403 ([Salesforce Process Approvals](https://developer.salesforce.com/docs/atlas.en-us.api_rest.meta/api_rest/resources_process_approvals.htm))

**[Official] จุดยืนของ guideline:** Zalando #138 "MUST avoid actions — think about resources" และ #141 "MUST keep URLs verb-free" โดยให้คิดแบบ "letter box" ชื่อ *cancellations* ([Zalando #138](https://opensource.zalando.com/restful-api-guidelines/#138), [#141](https://opensource.zalando.com/restful-api-guidelines/#141)) **[Inference]** `/steps/{stepName}` อ่านได้เป็น sub-resource คำนาม จึงเข้ากับ Zalando ได้ ขณะที่ `/actions` เป็นการแปลงคำสั่งให้เป็น resource ซึ่งขัดกับ #141 อยู่บ้าง ในแหล่งที่อ่านทั้งหมด ไม่มี guideline ไหนรับรอง endpoint "commands" กลางที่ใส่ชื่อ action ไว้ใน body ข้อสรุปนี้มาจากการที่ไม่มีข้อความรับรองเลย ไม่ใช่จากข้อความที่ห้ามไว้ตรงๆ

| Precedent | รูปแบบ | ตำแหน่งของ action | status เมื่อ transition ผิด |
|---|---|---|---|
| Jira transitions | B + discovery GET | body (`transition.id`) | 400 |
| Camunda 8 v2 | engine-generic | path lifecycle + body `action`/`name` | 409 |
| AWS Step Functions | B (token) | body (`taskToken`) | 400 |
| Kubernetes | subresource คงที่ | path | 409 conflict / 422 invalid |
| Azure, Google AIP | `:verb` ต่อ action | path | ไม่ได้กำหนดในหน้าที่อ่าน |
| Stripe, PayPal, GitHub | sub-path ต่อ action | path | Stripe ใช้ code เฉพาะ, GitHub 405/409 |

---

## เทียบสามแบบเคียงกัน: baseline, A และ B

ตารางนี้เป็น **[Inference]** ที่สังเคราะห์จากหลักฐานในหัวข้อก่อนหน้า ส่วนที่เป็น [Measured] ระบุไว้ในช่อง

| มิติ | Baseline (`PUT /{id}/income`) | A (`PUT /{id}/steps/{step}`) | B (`POST /{id}/actions` + `action`) |
|---|---|---|---|
| Contract / codegen | operation ละ DTO ไม่มี `oneOf` | A-(ii) เหมือน baseline; A-(i) ต้องใช้ `oneOf` + `stepType` แล้วให้ server เทียบเอง | `oneOf` + discriminator บน `action` ต้องพึ่ง generator ที่ยังติด ✗ ในตาราง feature |
| Binding | `@Valid @RequestBody` ปกติ | enum แบบ case-sensitive ([Measured]) ต้องมี slug converter และอ่าน `JsonNode` แล้ว `treeToValue` | Jackson 3 sealed + `@JsonTypeName` ([Measured]) type id case-sensitive |
| Validation | `MethodArgumentNotValidException` | validate เองด้วย `Validator` (หรือใช้ method คงที่) | `@Valid` cascade เข้า `data` ([Measured]) |
| Status codes | 400/404/409/412/422/428 | เพิ่ม 404 unknown-step (ต้อง remap จาก 400 [Measured]); 400 mismatch เฉพาะ A-(i) | 400 unknown-action; 403 ต่อ action เกิดหลัง 400 |
| Security (Spring) | rule ละ path | rule เดียว + `AuthorizationManager` อ่าน `{step}` ก่อน parse | URL rule แบบหยาบ + ตรวจต่อ action หลัง parse |
| Gateway (Apigee) | flow ละ path | flow ละ step (`MatchesPath`) ต้องระวังลำดับ | `ExtractVariables` JSONPayload, ต้องเป็น `application/json`, ต้องมี catch-all fail-closed, เสี่ยง key ซ้ำ |
| Metrics / tracing | `uri`/`http.route` แยกต่อ step ได้เลย | template เดียว + `loan.step` (อ่านได้จาก path) | template เดียว + `loan.action` (ได้หลัง binding; 4xx ช่วงแรกเป็น `none`) |
| Access log / audit | เห็น step | เห็น step | ไม่เห็น ต้องเก็บ `action` ใน audit |
| Idempotency | key ต่อ path, PUT idempotent | เหมือน baseline + fingerprint `(step, payload)` | ต้องมี `action` ใน fingerprint เพราะ URI เดียวกัน; POST ไม่ idempotent |
| Discovery ของ allowed actions | `allowedActions[].href` ต่างกันต่อ step | `href` ต่างกันต่อ step; `/steps/{step}/schema` ใช้กับ dynamic step ได้ | `href` เหมือนกันหมด ใช้ `action` แยก; ถ้า dynamic ต้องมี metadata ต่อ action แบบ Jira |
| Evolution / breaking change | เพิ่ม step = path ใหม่ (non-breaking) | A-(ii) เพิ่ม path; A-(i) `request-parameter-enum-value-added` + `request-body-one-of-added` | `request-body-one-of-added` + `request-body-discriminator-mapping-added` |
| Camunda adapter | เหมือนกัน | เหมือนกัน | เหมือนกัน |

**[Vendor/Blog]** oasdiff (pkg.go.dev แสดง v1.45.0 แต่เตือนว่าอาจไม่ใช่เวอร์ชันล่าสุดของ module) มี check ID สำหรับ `one-of`, `discriminator` และ `enum-value-added` ตามที่ตารางอ้าง ([oasdiff checker](https://pkg.go.dev/github.com/oasdiff/oasdiff/checker)) และ Optic ชี้ว่าการเพิ่ม variant ของ `oneOf` ใน request ไม่เป็นปัญหา แต่ใน response อาจทำให้ breaking ได้ ([Optic](https://useoptic.com/blog/advanced-breaking-changes)) **[Inference]** ความเสี่ยงด้าน compatibility ที่แท้จริงในทั้งสามแบบคือฝั่ง response คือ `allowedActions[].action` และ `currentStep` ที่มีค่าใหม่เพิ่มขึ้น (`response-property-enum-value-added`) ไม่ใช่ฝั่ง request

---

## Conclusion

การเลือกระหว่าง A กับ B จริงๆ แล้วคือการเลือกว่า **ชื่อ step จะไปปรากฏใน infrastructure ชั้นไหนบ้าง** ถ้า step อยู่ใน URL ทุกชั้นที่อ่าน URL ได้ ทั้ง Apigee, Spring Security filter, access log และ metric ก็ตั้ง policy ต่อ step ได้ฟรี ถ้าอยู่ใน body ทุกชั้นเหล่านั้นต้อง parse JSON เองหรือรอให้แอปบอก เมื่อมองแบบนี้ A-(ii) ไม่ได้เป็นทางสายกลางระหว่าง baseline กับ B แต่เป็น baseline ที่ย้ายความเป็น generic ไปไว้ใน server ส่วน B คือการตัดสินใจเชิงสถาปัตยกรรมที่ย้าย policy ทั้งหมดเข้าไปในแอป ซึ่งคุ้มก็ต่อเมื่อ policy อยู่ในแอปอยู่แล้ว เช่น action ที่ admin ตั้งค่าได้

ข้อค้นพบที่ใช้ได้ทันทีมีสามข้อ ข้อแรก ค่า default ของ Boot 4.1.3 ขัดกับ contract ที่ดูเข้มงวดในสามจุด คือ enum ใน path เป็น case-sensitive และได้ 400, Jackson ยอมรับ field ที่ไม่รู้จัก และ error body ไม่มีรายการ field ดังนั้น test ของ web layer ต้องครอบทั้งสามจุดนี้ ไม่ว่าจะเลือก option ไหน ข้อสอง fingerprint ที่คำนวณจาก `(step, typed payload)` หลัง binding ทำให้ความเสี่ยงด้าน idempotency ของ A และ B เท่ากัน ข้อสาม เพราะ use case, outbox และ Camunda adapter เหมือนกันทุกบรรทัด ทีมจึงเริ่มด้วย A แล้วเพิ่ม `/actions` เป็น facade ทีหลังได้ ถ้ามี action แบบ admin-configurable เพิ่มเข้ามา โดยไม่ต้องแก้ domain

---

## Open questions / gaps

**ยังไม่ได้วัด (Spring/Jackson):** ยังไม่ได้ทดสอบ `EXISTING_PROPERTY` + `visible = true` กับ record component `action` ยังไม่ได้ยืนยันว่า `@JsonIgnore` บน `step()`/`payload()` จำเป็นตอน serialize `ActionCommand` หรือไม่ ยังไม่ได้ยืนยันว่า Jackson 3 serialize record ตามลำดับ component อย่างเสถียร ซึ่ง fingerprint ต้องพึ่งข้อนี้ และยังไม่ได้วัดว่า exception ที่โยนจาก `HandlerInterceptor.preHandle` ไปถึง advice ตามที่คาดไว้

**เวอร์ชันที่ขัดกัน:** BOM ของ Boot 4.1.3 pin Framework ไว้ที่ 7.0.11 แต่ docs ปัจจุบันอธิบายพฤติกรรมของ 7.1 (เช่นเรื่อง `instance` ของ ProblemDetail) ให้รัน `mvn dependency:tree` ในโปรเจกต์จริงเพื่อยืนยัน และ set `instance` เองใน advice docs ของ Spring Security 7.2 ยังใช้คำว่า "Ant" ขัดกับ migration guide ที่บอกว่าใช้ `PathPatternRequestMatcher` ส่วน generic signature ของ `AuthorizationManager#authorize` ใน 7.2 ยังไม่ได้ยืนยัน

**Codegen และเอกสาร:** ยังไม่ได้รัน openapi-generator 7.28.0 หรือ springdoc 3.1.x/3.2.x กับ schema ของ B ไม่ได้ตรวจว่า springdoc เข้าใจ sealed type ที่ไม่มี `@JsonSubTypes` หรือไม่ ไม่ได้ตรวจ generator ฝั่ง TypeScript ตัวอื่น (openapi-typescript, Orval, Kiota) ไม่ได้ดึงระดับความรุนแรงของแต่ละ check ใน oasdiff และไม่ได้ตรวจว่า OAS 3.2 มีกลไกผูก path parameter เข้ากับ body หรือไม่

**Camunda 8.10:** javadoc ที่ดูได้คือ 8.10.0-alpha3 ไม่ใช่ GA ส่วน bytecode ที่อ่านคือ 8.8.3 ยังไม่ได้ยืนยันว่า `join()` โยน exception type ใดเมื่อ Camunda ปฏิเสธ command และ correlate คืน status ใดเมื่อไม่พบ subscription (หน้า spec ระบุแค่ 200, 400, 403, 404, 500 และ 503 โดย 404 เขียนไว้แค่ "Not found") ให้ดักที่ `ClientException` หรือ `RuntimeException` ที่ขอบ adapter ยังไม่ได้ยืนยันว่า `@Async` ของ `@ApplicationModuleListener` ต้องเปิด `@EnableAsync` เองหรือไม่

**Apigee และ observability:** ยังไม่ได้ยืนยันว่า `MatchesPath` เป็น case-sensitive หรือไม่ ไม่ได้ยืนยันว่า `application/json; charset=utf-8` ผ่านเงื่อนไข ExtractVariables หรือไม่ (เอกสารเขียนแบบ exact ว่า "is `application/json`" ขณะที่ส่วน XML ระบุ wildcard อย่าง `application/*+xml` ไว้ชัด จึงควรทดสอบกับ proxy จริง) ไม่ได้ยืนยันว่า JSONPath ของ Apigee กับ Jackson จัดการ key ซ้ำอย่างไร ไม่ได้ยืนยันชื่อ element ของ JSONThreatProtection และไม่มีตัวเลข latency ของการ extract JSONPayload บน body ขนาดใหญ่ ส่วนหน้า docs ของ Spring บอกว่า low-cardinality key ไปที่ "metrics only" ซึ่งขัดกับพฤติกรรมที่พบบ่อยของ Micrometer Tracing ที่ใส่ key เหล่านี้เป็น span tag ด้วย ข้อนี้ยังไม่ได้ยืนยัน และยังไม่ได้ยืนยันบนหน้า docs ของ Boot 4.1 ว่า Boot ใช้ bean ของ `ServerRequestObservationConvention` ให้อัตโนมัติ

**Precedent และ RFC:** หน้า Jira REST v3 โหลดไม่ได้ในรอบ validate จึงยืนยันซ้ำไม่ได้ รายละเอียดของ Jira มาจาก OpenAPI spec ของ Atlassian ที่อ่านในรอบค้นคว้า Salesforce Process Approvals และ ServiceNow ยังไม่ได้ยืนยัน ไม่พบเอกสารทางการที่อธิบายว่าทำไม Atlassian เลือก design แบบ body เนื้อหาของ Zalando #220 และ #257 ดึงมาไม่ได้ ถ้อยคำของ RFC 9110, 9457 และ 6585 ไม่ได้ดึงหน้ามาใหม่ในรอบนี้ ต้องตรวจคำที่ยกมาอีกครั้ง และไม่มีแหล่งที่เป็นทางการซึ่งตัดสินเรื่อง "unknown step 404 หรือ 400" และ "unknown action 400 หรือ 422" ทั้งสองข้อเป็นข้อตกลงที่ทีมต้องเลือกเองแล้วเขียนลงใน contract
