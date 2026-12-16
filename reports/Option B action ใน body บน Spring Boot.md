# Option B บน Spring Boot: endpoint เดียวรับ `{action, data}` แล้วให้ handler registry ตัดสินทุกอย่างหลังอ่าน body

**คำตอบสั้น:** ทำ Option B (`POST /loan-applications/{id}/actions` กับ body `{"action": "...", "data": {...}}`) ให้ปลอดภัยบน Spring Boot ได้ ถ้ายึดหลักเดียว: **envelope เท่านั้นที่ Spring bind ให้ ส่วน `data` ให้ handler ของ action นั้นเป็นคน bind และ validate เอง** แล้วเรียงลำดับใน pipeline ให้ถูก: หา action, เช็ค role, bind และ validate data, เช็ค idempotency, โหลด aggregate, เช็ค If-Match, ทำ transition ใน domain, flush, ส่ง event ผ่าน outbox ไป Camunda หลัง commit ทุกข้อในรายงานนี้มาจาก reference project ที่ compile และผ่าน test 30 ตัวบน Spring Boot 4.1.3 และตรวจกับ official docs อีกรอบแล้ว

---

## วิธีอ่านรายงานนี้

**ขอบเขต:** รายงานนี้ครอบคลุมเฉพาะ Spring Boot project: domain, application, web layer, security, persistence และ adapter ที่คุยกับ Camunda 8 ไม่ครอบคลุม BPMN model, API gateway, frontend และการ deploy ใครต้องการเทียบ Option A กับ B ให้อ่าน `reports/Camunda step ใน path หรือ body.md` ก่อน รายงานนี้เริ่มจากจุดที่ตัดสินใจแล้วว่าจะใช้ B

**เวอร์ชันที่ใช้วัด:** Spring Boot 4.1.3 (Spring Framework 7.0.11, Jackson 3.1.8, Spring Security 7), Java 21, Spring Modulith 2.2.0, `camunda-spring-boot-starter` 8.10.0 และ H2 สำหรับ test เอกสารของ Spring ที่เปิดอ่านเป็นรุ่น 7.1/7.2 ซึ่งใหม่กว่า jar ที่ Boot 4.1.3 pin ไว้ ดังนั้นเมื่อ docs กับผลวัดไม่ตรงกัน ให้ถือผลวัดเป็นหลัก

**Reference project:** โค้ดทั้งหมดอยู่ที่ `research_notes/Option B action ใน body บน Spring Boot/reference-impl/` สั่ง `mvn test` ได้ 30 tests ผ่านหมด **[Measured]** โค้ดในบท "โค้ดอ้างอิงทีละไฟล์" ดึงมาจากไฟล์จริงทุกบรรทัด ไม่ได้เขียนใหม่ จึงใช้เป็น base knowledge ให้ skill copy pattern ไปได้ตรงๆ ผลวัดละเอียดอยู่ที่ `measurements_and_sources.md` ในโฟลเดอร์เดียวกัน

**ป้ายที่มา:** [Official] คือ spec, RFC หรือ docs ทางการของ vendor · [Pattern] คือแหล่งต้นทางของ design pattern ที่วงการอ้างกัน (Fowler, Hohpe/Woolf, Cockburn, Richardson) · [Measured] คือวัดจาก reference project · [Vendor/Blog] คือ issue, blog หรือ precedent ของบริษัท · [Inference] คือข้อสรุปของผู้เขียน

---

## คำตัดสิน

**ใช้ Option B ได้ แต่ต้องย้าย 4 อย่างที่ Option A ได้ฟรีจาก URL มาไว้ในโค้ด:** (1) การเลือก type ของ payload (2) การ authorize ราย action (3) ข้อความ error ที่ชี้ field ได้ถูก และ (4) fingerprint ของ idempotency ที่ต้องรวม `action` ไว้ด้วย reference project ทำทั้ง 4 อย่างใน `LoanApplicationService.execute()` ที่เดียว **[Measured]**

ผลที่ตามมาของการเลือก B:

| เรื่อง | ได้อะไร | เสียอะไร / ต้องทำเพิ่ม |
|---|---|---|
| Routing | controller method เดียว เพิ่ม action ใหม่ไม่ต้องแก้ controller | Spring MVC เลือก handler จาก body ไม่ได้ ต้องมี `ActionHandlerRegistry` |
| Payload type | `data` แต่ละ action เป็น record ของตัวเอง | ต้อง bind สองรอบ: envelope ก่อน แล้ว `data` ด้วย strict `JsonMapper` **[Measured]** |
| Authorization | rule ราย action อยู่ใกล้ business logic | Spring Security "only matches paths" ([Spring Security](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)) **[Official]** URL rule ทำได้แค่ "ใครเรียก /actions ได้บ้าง" |
| Validation error | ชี้ field ด้วย JSON Pointer `/data/...` ได้ | default ของ Spring ไม่มี `errors[]` ต้องสร้างเอง **[Measured]** |
| Idempotency | key เดียวครอบทุก action | fingerprint ต้อง hash ทั้ง body (`action` + `data`) ไม่ใช่แค่ `data` **[Inference]** |
| Observability | metric `uri` เดียวคือ `/loan-applications/{id}/actions` | แยก metric ราย action ต้องเพิ่ม tag เอง **[Inference]** |
| Contract | list action เป็นข้อมูลได้ (`allowedActions`) | codegen ได้ type ของ `data` ยากกว่า A (ดูรายงาน A vs B) |

**ข้อยกเว้น:** ถ้าชุด step ตายตัวและรู้ตั้งแต่ design ให้กลับไปใช้ endpoint ต่อ step หรือ Option A ตามรายงานก่อนหน้า Option B คุ้มเมื่อชุด action เปลี่ยนตาม status หรือ config (แบบ Jira transitions) หรือเป็น BFF ภายในที่ทีมเดียวคุมทั้ง client และ server **[Inference]**

**กฎตัดสินใจ:** ใช้ B เมื่อ "action คือข้อมูล" คือ client ต้องถามว่าตอนนี้ทำอะไรได้บ้างแล้วส่งชื่อ action กลับมา ถ้า "action คือ API" คือ client รู้ล่วงหน้าว่าจะเรียกอะไรและต้องการ type ชัดจาก codegen ให้ใช้ path ต่อ step

---

## Concept design ที่ใช้อ้างอิง

design นี้ไม่ได้คิดขึ้นใหม่ แต่ละส่วนมี concept ที่มีที่มารองรับ ตารางนี้บอกว่า concept ไหนไปอยู่ตรงไหนของโค้ด

| Concept | ใช้ตรงไหน | แหล่ง |
|---|---|---|
| Task-based command | `action` ใน body เป็นชื่องาน (`SUBMIT_INCOME`) ไม่ใช่การ set field `status` | [Microsoft CQRS](https://learn.microsoft.com/en-us/azure/architecture/patterns/cqrs) **[Official]** |
| Command Message | envelope `{action, data}` คือ command message ที่ส่งผ่าน HTTP | [EIP: Command Message](https://www.enterpriseintegrationpatterns.com/patterns/messaging/CommandMessage.html) **[Pattern]** |
| Aggregate เป็น consistency boundary | `LoanApplication` คุม transition table และ `@Version` หนึ่ง transaction ต่อหนึ่ง aggregate | [Fowler: DDD Aggregate](https://martinfowler.com/bliki/DDD_Aggregate.html) **[Pattern]** |
| Ports and Adapters | `WorkflowPort` อยู่ใน application ส่วน `CamundaWorkflowAdapter` อยู่ใน adapter | [Cockburn: Hexagonal Architecture](https://alistair.cockburn.us/hexagonal-architecture/) **[Pattern]** |
| Transactional outbox | event ถูกบันทึกใน publication log ของ Spring Modulith ใน transaction เดียวกับ business change | [microservices.io](https://microservices.io/patterns/data/transactional-outbox.html) **[Pattern]**, [Spring Modulith Events](https://docs.spring.io/spring-modulith/reference/events.html) **[Official]** |
| Problem Details | ทุก error เป็น `application/problem+json` มี `type` คงที่ และ extension `errors[]` | [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html) **[Official]** |
| Conditional request | `ETag` = `@Version`, `If-Match` บังคับ, ไม่ส่งได้ 428, ไม่ตรงได้ 412 | [RFC 9110 §13.1.1](https://www.rfc-editor.org/rfc/rfc9110.html#name-if-match), [RFC 6585 §3](https://www.rfc-editor.org/rfc/rfc6585.html#section-3) **[Official]** |
| Idempotency-Key | key ผูกกับ actor + application, เก็บ fingerprint, ใช้ซ้ำกับ payload ต่างได้ 422 | [draft-ietf-httpapi-idempotency-key-header-09](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/) **[Official]** (draft) |
| Message correlation | หลัง commit ส่ง message ไป Camunda ด้วย `messageId` และ TTL | [Camunda 8 Messages](https://docs.camunda.io/docs/components/concepts/messages/) **[Official]** |
| Transitions เป็นข้อมูล | `allowedActions` ใน response คล้าย `GET .../transitions` ของ Jira | Jira Cloud REST v3 (อ่านจาก OpenAPI spec ของ Atlassian ในรอบก่อน รอบนี้เปิดหน้าไม่ได้) **[Vendor/Blog]** |

**Task-based command:** Microsoft ยกตัวอย่างว่าให้ใช้ command แบบ "Book hotel room" แทน "Set ReservationStatus to Reserved" **[Official]** นี่คือเหตุผลที่ client ส่ง `"action": "CONFIRM"` แทนการ `PATCH {"status":"CONFIRMED"}` เพราะ server เป็นคนตัดสินว่า status ถัดไปคืออะไร ไม่ใช่ client

**แต่อย่าลาก CQRS มาทั้งก้อน:** Fowler เตือนว่าสำหรับระบบส่วนใหญ่ CQRS เพิ่มความซับซ้อนที่เสี่ยง ([Fowler: CQRS](https://martinfowler.com/bliki/CQRS.html)) **[Pattern]** reference project จึงใช้แค่ "command เป็นงาน" ส่วน read กับ write ยังใช้ table เดียวกัน (`LoanApplicationView` สร้างจาก entity ตรงๆ) **[Inference]**

**Aggregate และ transaction:** Fowler สรุปว่า transaction ไม่ควรข้าม aggregate boundary **[Pattern]** ดังนั้นหนึ่ง action แตะ `LoanApplication` หนึ่งตัวเท่านั้น การแจ้ง Camunda ไม่อยู่ใน transaction นั้น แต่ไปทาง outbox

**Outbox:** microservices.io อธิบายว่าให้เก็บ message ลง database เป็นส่วนหนึ่งของ transaction ที่แก้ business entity **[Pattern]** Spring Modulith ทำแบบนี้ให้โดยบันทึก event publication "as part of the original business transaction" ([Spring Modulith Events](https://docs.spring.io/spring-modulith/reference/events.html)) **[Official]** ผลคือถ้า commit สำเร็จ event จะไม่หาย ถ้า Camunda ล่ม publication จะค้างและส่งซ้ำได้ **[Measured]**

**Problem Details:** RFC 9457 ให้ `type` เป็น URI reference และกำหนดว่า client MUST ignore extension ที่ไม่รู้จัก **[Official]** จึงเพิ่ม `errors`, `currentStatus` และ `supportedActions` ได้โดย client เก่าไม่พัง

**428 กับ lost update:** RFC 6585 บอกว่า 428 มีไว้กัน lost update แต่ §7.1 เตือนว่า client จะพึ่ง 428 อย่างเดียวไม่ได้ **[Official]** reference project จึงบังคับ `If-Match` ที่ server และยังมี `@Version` เป็นด่านสุดท้ายตอน flush **[Measured]**

**เสียงค้าน:** Zalando guideline #138 เขียนว่า "MUST avoid actions — think about resources" ([Zalando](https://opensource.zalando.com/restful-api-guidelines/)) **[Official]** ถ้าองค์กรใช้ Zalando เป็นมาตรฐาน Option B จะขัดกฎตรงๆ ต้องขอ exception หรือเปลี่ยนเป็น resource อย่าง `POST /{id}/confirmations` แทน **[Inference]**

---

## Contract ของ API

**Endpoint ทั้งหมด:**

| Method | Path | ใช้ทำอะไร | Header ที่บังคับ | สำเร็จ |
|---|---|---|---|---|
| `POST` | `/loan-applications` | เปิด application ใหม่ (status `DRAFT`) และเริ่ม process ใน Camunda หลัง commit | – | `201` + `Location` + `ETag: "0"` |
| `GET` | `/loan-applications/{id}` | อ่าน status, data และ `allowedActions` ของ caller คนนี้ | – | `200` + `ETag` |
| `POST` | `/loan-applications/{id}/actions` | ทำ action ใดก็ได้ใน `allowedActions` | `If-Match`, `Idempotency-Key` | `200` + `ETag` ใหม่ |

**Action catalogue:** ทุก action เรียก endpoint เดียวกัน ต่างกันที่ `action` และ shape ของ `data`

| `action` | ทำได้จาก status | ไปที่ status | role | `data` | แจ้ง Camunda |
|---|---|---|---|---|---|
| `SUBMIT_PERSONAL_INFO` | `DRAFT`, `PERSONAL_INFO_SUBMITTED` | `PERSONAL_INFO_SUBMITTED` | APPLICANT | `fullName`, `birthDate` | ไม่ |
| `SUBMIT_INCOME` | `PERSONAL_INFO_SUBMITTED`, `INCOME_SUBMITTED` | `INCOME_SUBMITTED` | APPLICANT | `monthlyIncome`, `employerName` | ไม่ |
| `SUBMIT_DOCUMENTS` | `INCOME_SUBMITTED`, `DOCUMENTS_SUBMITTED` | `DOCUMENTS_SUBMITTED` | APPLICANT | `documentIds[]` | ไม่ |
| `CONFIRM` | `DOCUMENTS_SUBMITTED` | `CONFIRMED` | APPLICANT | `termsAccepted: true` | ใช่ `loan-application-confirmed` |
| `CANCEL` | ทุก status ที่ยังไม่จบ | `CANCELLED` | APPLICANT, OFFICER | `reason` (optional) | ใช่ `loan-application-cancelled` |

**ข้อแนะนำ:** ส่งเฉพาะ milestone (`CONFIRM`, `CANCEL`) ไป Camunda ส่วนข้อมูลแต่ละ step ที่ยังเป็น draft ให้อยู่ใน database ของ API เอง process จะได้ไม่ต้องรู้ลำดับหน้าจอ และ client แก้ step เดิมซ้ำได้โดยไม่สร้าง message ขยะ **[Inference]**

**ตัวอย่าง request และ response จริง** (ตัดมาจาก output ของ test, id ย่อเป็น `…`) **[Measured]**:

```http
POST /loan-applications/…/actions
If-Match: "0"
Idempotency-Key: key-1-abcdef
Content-Type: application/json

{"action":"SUBMIT_PERSONAL_INFO","data":{"fullName":"Alice A.","birthDate":"1990-04-01"}}

HTTP/1.1 200
ETag: "1"
Content-Type: application/json

{"id":"…","status":"PERSONAL_INFO_SUBMITTED","version":1,"fullName":"Alice A.","birthDate":"1990-04-01",
 "monthlyIncome":null,"employerName":null,"documentIds":[],"confirmedAt":null,
 "allowedActions":[{"action":"SUBMIT_PERSONAL_INFO","method":"POST","href":"/loan-applications/…/actions"},
                   {"action":"SUBMIT_INCOME","method":"POST","href":"/loan-applications/…/actions"},
                   {"action":"CANCEL","method":"POST","href":"/loan-applications/…/actions"}]}
```

`allowedActions` คิดจากสองอย่างพร้อมกัน คือ transition ที่เปิดอยู่ใน status ปัจจุบัน และ role ของ caller ใน status `DRAFT` applicant เห็น `SUBMIT_PERSONAL_INFO` กับ `CANCEL` แต่ officer เห็นแค่ `CANCEL` **[Measured]**

**Error catalogue:** ทุกตัวเป็น `application/problem+json` client ควร switch ด้วย `type` ไม่ใช่ `detail`

| Status | `type` (ต่อท้าย `https://api.example.com/problems/`) | เกิดเมื่อ | extension |
|---|---|---|---|
| 400 | `unknown-action` | `action` ไม่อยู่ใน catalogue | `supportedActions` |
| 400 | `invalid-payload` | envelope ผิด (`/action` ว่าง), `data` ผิด type, มี field ของ action อื่น, ผิด Bean Validation, `Idempotency-Key` ผิด format | `errors[]` ที่มี `pointer` หรือ `header` |
| 400 | (default ของ Spring, ไม่มี `type`) | ไม่ส่ง `Idempotency-Key` | – |
| 403 | `forbidden-action` | role ของ caller ทำ action นี้ไม่ได้ | – |
| 404 | `not-found` | ไม่มี id หรือ applicant พยายามเข้าถึง application ของคนอื่น | – |
| 409 | `action-not-allowed` | action ไม่อยู่ใน transition ของ status ปัจจุบัน | `action`, `currentStatus` |
| 409 | `concurrent-request` | สอง request ใช้ `Idempotency-Key` เดียวกันพร้อมกันแล้วชน primary key ของ `idempotency_record` (safety net: วัดแล้ว race จริงจบที่ 412 ก่อน ดูบท Test) | – |
| 412 | `stale-version` | `If-Match` ไม่ตรงกับ version ปัจจุบัน หรือแพ้ race ตอน flush (รวมถึง request ซ้ำที่ใช้ key เดียวกันพร้อมกัน) | header `ETag` ปัจจุบัน |
| 422 | `idempotency-key-reused` | key เดิมแต่ body ต่างไป | – |
| 428 | `precondition-required` | ไม่ส่ง `If-Match` | – |

ตัวอย่าง error จริง **[Measured]**:

```json
{"type":"https://api.example.com/problems/action-not-allowed","title":"Action not allowed in current status",
 "status":409,"detail":"Action SUBMIT_INCOME is not allowed when status is DRAFT",
 "instance":"/loan-applications/…/actions","action":"SUBMIT_INCOME","currentStatus":"DRAFT"}

{"type":"https://api.example.com/problems/invalid-payload","title":"Invalid request payload","status":400,
 "detail":"Request payload is invalid","instance":"/loan-applications/…/actions",
 "errors":[{"pointer":"/data/birthDate","detail":"must be a past date"},
           {"pointer":"/data/fullName","detail":"must not be blank"}]}
```

**ลำดับ 400/403/404/409:** reference project เช็ค role ก่อน validate `data` และเช็ค status หลังโหลด aggregate ดังนั้น officer ที่ส่ง `SUBMIT_PERSONAL_INFO` ด้วย data ผิดจะได้ 403 ก่อน ไม่ได้ 400 เพราะคนที่ไม่มีสิทธิ์ไม่ควรได้รู้ validation rule ส่วน applicant คนอื่นได้ 404 ไม่ใช่ 403 เพื่อไม่ให้รู้ว่ามี id นั้นอยู่ **[Measured]** **[Inference]**

**Header เสริม:** response ที่ replay จาก idempotency store มี `Idempotent-Replayed: true` ชื่อนี้เป็น convention ของ project ไม่ได้อยู่ใน IETF draft **[Inference]**

---

## โครงสร้าง project

package แบ่งตาม Ports and Adapters ทิศ dependency คือ `api` และ `adapter` พึ่ง `application` ซึ่งพึ่ง `domain` ส่วน `domain` ไม่พึ่งใครนอกจาก JPA annotation

```text
com.example.loan
├── domain/                      ← ไม่รู้จัก HTTP, Jackson, Camunda
│   ├── LoanStatus               enum ของ status
│   ├── ActionType               transition table: from → target, notifiesWorkflow
│   ├── LoanApplication          @Entity aggregate, @Version, mutator ราย action
│   ├── ActionNotAllowedException
│   ├── LoanApplicationOpened    domain event
│   ├── ActionAccepted           domain event (ไป outbox)
│   └── LoanApplicationRepository
├── application/                 ← use case, ไม่รู้จัก HTTP header หรือ Spring Security type
│   ├── command/                 sealed ActionData + record ต่อ action (Bean Validation)
│   ├── handler/                 ActionHandler ต่อ action (@Component)
│   ├── port/WorkflowPort        สิ่งที่ use case ต้องการจาก workflow engine
│   ├── ActionHandler, ActionHandlerRegistry
│   ├── ActionPayloadReader      phase 2: JsonNode → record + validate
│   ├── RequestFingerprint, IdempotencyStore, IdempotencyRecord
│   ├── VersionPrecondition      parse If-Match, strong comparison
│   ├── LoanApplicationService   pipeline ทั้งหมด
│   ├── LoanApplicationView, AllowedAction, LoanApplicationViewAssembler
│   └── Actor, Roles, exceptions
├── api/                         ← HTTP เท่านั้น
│   ├── ActionRequest            phase 1: envelope {action, data: JsonNode}
│   ├── LoanApplicationController
│   ├── ApiExceptionHandler      exception → ProblemDetail
│   └── ProblemTypes
├── adapter/camunda/
│   ├── CamundaWorkflowAdapter   implements WorkflowPort ด้วย CamundaClient
│   └── WorkflowEventRelay       @ApplicationModuleListener หลัง commit
└── config/                      SecurityConfig, ClockConfig
```

**pom.xml:** Boot parent 4.1.3, Modulith BOM 2.2.0 และ Camunda starter 8.10.0 ซึ่ง docs ของ Camunda ระบุว่า starter ตัวนี้ bundle Spring Boot 4.1.x ([Camunda Spring Boot Starter](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/)) **[Official]**

`pom.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>4.1.3</version>
  </parent>
  <groupId>com.example</groupId>
  <artifactId>loan-workflow-api</artifactId>
  <version>0.0.1-SNAPSHOT</version>
  <properties>
    <java.version>21</java.version>
    <spring-modulith.version>2.2.0</spring-modulith.version>
    <camunda.version>8.10.0</camunda.version>
  </properties>
  <dependencyManagement>
    <dependencies>
      <dependency>
        <groupId>org.springframework.modulith</groupId>
        <artifactId>spring-modulith-bom</artifactId>
        <version>${spring-modulith.version}</version>
        <type>pom</type>
        <scope>import</scope>
      </dependency>
    </dependencies>
  </dependencyManagement>
  <dependencies>
    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-webmvc</artifactId></dependency>
    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-validation</artifactId></dependency>
    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-data-jpa</artifactId></dependency>
    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-security</artifactId></dependency>
    <dependency><groupId>org.springframework.modulith</groupId><artifactId>spring-modulith-starter-jpa</artifactId></dependency>
    <dependency><groupId>io.camunda</groupId><artifactId>camunda-spring-boot-starter</artifactId><version>${camunda.version}</version></dependency>
    <dependency><groupId>com.h2database</groupId><artifactId>h2</artifactId><scope>runtime</scope></dependency>
    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-test</artifactId><scope>test</scope></dependency>
    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-webmvc-test</artifactId><scope>test</scope></dependency>
    <dependency><groupId>org.springframework.security</groupId><artifactId>spring-security-test</artifactId><scope>test</scope></dependency>
  </dependencies>
  <build>
    <plugins>
      <plugin><groupId>org.springframework.boot</groupId><artifactId>spring-boot-maven-plugin</artifactId></plugin>
    </plugins>
  </build>
</project>
```

**application.yaml:**

`src/main/resources/application.yaml`

```yaml
spring:
  application:
    name: loan-workflow-api
  jpa:
    open-in-view: false
  modulith:
    events:
      # re-deliver publications left incomplete by a crash or a failed listener
      republish-outstanding-events-on-restart: true

camunda:
  client:
    rest-address: http://localhost:8088
    grpc-address: http://localhost:26500
```

**META-INF/orm.xml:** entity `JpaEventPublication` ของ Spring Modulith 2.2.0 map `serializedEvent` ด้วย `@Column(nullable = false)` เฉยๆ ไม่มี `length` (ตรวจด้วย `javap`) **[Measured]** ถ้าให้ Hibernate สร้าง schema เอง column `serialized_event` จะเป็น `VARCHAR(255)` event ที่ยาวกว่านั้นจะ insert ไม่ได้ (`Value too long for column "SERIALIZED_EVENT CHARACTER VARYING(255)"`) แล้ว action ตอบ 500 **[Measured]** ไฟล์นี้ override ความยาวให้เป็น text ยาวสุดของ dialect (CLOB บน H2, `text` บน PostgreSQL) ถ้า production ใช้ Flyway หรือ Liquibase ให้สร้างตาราง `event_publication` เองด้วย column แบบ TEXT แทน

`src/main/resources/META-INF/orm.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!--
  Spring Modulith's JPA outbox entity maps serialized_event with a plain @Column, so a schema generated by
  Hibernate gets VARCHAR(255). Events that carry workflow variables or free text (e.g. a cancel reason)
  are often longer, and the insert then fails with a 500. This override asks for the longest text type of the dialect
  (Hibernate Length.LONG32: CLOB on H2, text on PostgreSQL).
  With Flyway/Liquibase in production, create event_publication yourself with a TEXT/CLOB column instead.
-->
<entity-mappings xmlns="https://jakarta.ee/xml/ns/persistence/orm"
                 xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                 xsi:schemaLocation="https://jakarta.ee/xml/ns/persistence/orm https://jakarta.ee/xml/ns/persistence/orm/orm_3_1.xsd"
                 version="3.1">
    <mapped-superclass class="org.springframework.modulith.events.jpa.JpaEventPublication" access="FIELD" metadata-complete="false">
        <attributes>
            <basic name="serializedEvent">
                <column length="2147483647"/>
            </basic>
        </attributes>
    </mapped-superclass>
</entity-mappings>
```

---

## Request pipeline ทีละชั้น

ส่วนนี้อธิบาย `POST /loan-applications/{id}/actions` หนึ่งครั้งเป็น workflow ทีละชั้น ลำดับมีผลกับ status code ที่ client ได้ และกับความปลอดภัย

ชั้น Security filter: Spring Security เช็คแค่ว่า caller login แล้วและมี role `APPLICANT` หรือ `OFFICER` สำหรับ path `/loan-applications/*/actions` ยังไม่รู้ว่าเป็น action อะไร เพราะ URL rule มองเห็นแค่ path **[Official]**
ชั้น Envelope binding: Spring MVC bind body เป็น `ActionRequest(action, JsonNode data)` และตรวจ `@NotBlank action` พร้อมกับตรวจ `@Pattern` ของ `Idempotency-Key` ถ้าผิดได้ 400 `invalid-payload` ที่มี `pointer: /action` หรือ `header: Idempotency-Key` **[Measured]**
ชั้น Controller: ไม่มี `If-Match` ตอบ 428 ทันที แล้วคำนวณ fingerprint จาก body ทั้งก้อน (`action` + `data`) แปลง `Authentication` เป็น `Actor` และสร้าง `ActionCommand`
ชั้น Resolve action: `ActionHandlerRegistry.resolve(name)` แปลงเป็น `ActionType` ถ้าไม่รู้จักได้ 400 `unknown-action` พร้อม `supportedActions`
ชั้น Role check: `handler.allowedRoles()` ไม่ตรงได้ 403 ทำตรงนี้ก่อน bind `data` เพื่อไม่ให้คนไม่มีสิทธิ์ได้รู้ validation rule
ชั้น Data binding: `ActionPayloadReader` ใช้ strict `JsonMapper` bind `data` เป็น record ของ action นั้น แล้วรัน Bean Validation error ทุกตัวมี JSON Pointer `/data/...` **[Measured]**
ชั้น Idempotency: หา record ด้วย scope key (actor + application + key) ถ้าเจอและ hash ตรงจะ replay response เดิม ถ้า hash ไม่ตรงได้ 422 ต้องทำก่อนเช็ค status เพราะ retry ของ request ที่สำเร็จไปแล้วจะเจอ status ใหม่และได้ 409 ผิดๆ ถ้าเช็ค status ก่อน **[Inference]**
ชั้น Load และ visibility: โหลด aggregate ถ้า applicant ไม่ใช่เจ้าของได้ 404
ชั้น If-Match: เทียบ version ปัจจุบันกับ ETag ที่ client ส่งมา ไม่ตรงได้ 412 พร้อม `ETag` ปัจจุบันใน header **[Measured]**
ชั้น Domain transition: handler เรียก mutator ของ aggregate ซึ่งเช็ค transition table ก่อนเปลี่ยน status ผิดได้ 409 `action-not-allowed`
ชั้น Flush: `saveAndFlush()` ให้ Hibernate ออก `UPDATE … WHERE version = ?` ทันที version จะขึ้นก่อนสร้าง ETag ใน response ถ้ามีคนแก้ไปก่อนจะได้ `ObjectOptimisticLockingFailureException` แล้ว map เป็น 412 **[Measured]**
ชั้น Outbox: `publishEvent(ActionAccepted)` Spring Modulith บันทึก publication ใน transaction เดียวกัน แล้วเก็บ response ลง `idempotency_record` ก่อน commit
ชั้น After commit: `WorkflowEventRelay` (`@ApplicationModuleListener`) รันบน thread อื่น ถ้าเป็น milestone จะ publish message ไป Camunda ถ้า Camunda ล่ม publication ค้างเป็น `FAILED` และ resubmit ได้ **[Measured]**

**ทำไม role check มาก่อน data binding แต่ status check มาหลังสุด:** role ไม่ต้องใช้ database จึงตัดได้เร็วและไม่เปิดเผยอะไร ส่วน status ต้องโหลด aggregate และต้องอยู่หลัง idempotency replay ถ้าสลับลำดับ client ที่ retry หลัง timeout จะได้ 409 แทน response เดิม **[Inference]**

---

## โค้ดอ้างอิงทีละไฟล์

ทุก block ด้านล่างคัดมาจาก `reference-impl/` ตามที่ compile และผ่าน test แล้ว **[Measured]** ไม่ได้ย่อ

### Domain: transition table และ aggregate

`ActionType` เป็นแหล่งเดียวของความจริงเรื่อง transition ทั้งการบังคับใช้ใน aggregate และ `allowedActions` ใน response อ่านจาก enum นี้ จึงไม่มีทางที่ API บอกว่าทำได้แต่ domain ปฏิเสธ **[Inference]**

`src/main/java/com/example/loan/domain/ActionType.java`

```java
package com.example.loan.domain;

import java.util.EnumSet;
import java.util.Set;

import static com.example.loan.domain.LoanStatus.*;

/**
 * The single transition table. Both enforcement (LoanApplication.transition)
 * and the allowedActions list in responses are derived from it.
 */
public enum ActionType {
    SUBMIT_PERSONAL_INFO(EnumSet.of(DRAFT, PERSONAL_INFO_SUBMITTED), PERSONAL_INFO_SUBMITTED, false),
    SUBMIT_INCOME(EnumSet.of(PERSONAL_INFO_SUBMITTED, INCOME_SUBMITTED), INCOME_SUBMITTED, false),
    SUBMIT_DOCUMENTS(EnumSet.of(INCOME_SUBMITTED, DOCUMENTS_SUBMITTED), DOCUMENTS_SUBMITTED, false),
    CONFIRM(EnumSet.of(DOCUMENTS_SUBMITTED), CONFIRMED, true),
    CANCEL(EnumSet.of(DRAFT, PERSONAL_INFO_SUBMITTED, INCOME_SUBMITTED, DOCUMENTS_SUBMITTED), CANCELLED, true);

    private final Set<LoanStatus> from;
    private final LoanStatus target;
    private final boolean notifiesWorkflow;

    ActionType(Set<LoanStatus> from, LoanStatus target, boolean notifiesWorkflow) {
        this.from = from;
        this.target = target;
        this.notifiesWorkflow = notifiesWorkflow;
    }

    public boolean isAllowedFrom(LoanStatus status) {
        return from.contains(status);
    }

    public LoanStatus target() {
        return target;
    }

    /** Only milestones go to Camunda; step drafts stay in the API's own database. */
    public boolean notifiesWorkflow() {
        return notifiesWorkflow;
    }
}
```

aggregate มี mutator ต่อ action แต่ละตัวเรียก `transition()` ก่อนแก้ field ส่วน `@Version` ใช้ทั้งเป็น ETag และเป็น optimistic lock

`src/main/java/com/example/loan/domain/LoanApplication.java`

```java
package com.example.loan.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "loan_application")
public class LoanApplication {

    @Id
    private UUID id;

    @Version
    private long version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private LoanStatus status;

    @Column(nullable = false, length = 100)
    private String applicantId;

    private String fullName;
    private LocalDate birthDate;
    @Column(precision = 14, scale = 2)
    private BigDecimal monthlyIncome;
    private String employerName;

    @ElementCollection
    @CollectionTable(name = "loan_application_document", joinColumns = @JoinColumn(name = "application_id"))
    @Column(name = "document_id", nullable = false)
    private List<String> documentIds = new ArrayList<>();

    private Instant confirmedAt;
    private String cancelReason;

    protected LoanApplication() {
        // JPA
    }

    public static LoanApplication open(UUID id, String applicantId) {
        LoanApplication app = new LoanApplication();
        app.id = id;
        app.applicantId = applicantId;
        app.status = LoanStatus.DRAFT;
        return app;
    }

    public void submitPersonalInfo(String fullName, LocalDate birthDate) {
        transition(ActionType.SUBMIT_PERSONAL_INFO);
        this.fullName = fullName;
        this.birthDate = birthDate;
    }

    public void submitIncome(BigDecimal monthlyIncome, String employerName) {
        transition(ActionType.SUBMIT_INCOME);
        this.monthlyIncome = monthlyIncome;
        this.employerName = employerName;
    }

    public void submitDocuments(List<String> documentIds) {
        transition(ActionType.SUBMIT_DOCUMENTS);
        this.documentIds.clear();
        this.documentIds.addAll(documentIds);
    }

    public void confirm(Instant now) {
        transition(ActionType.CONFIRM);
        this.confirmedAt = now;
    }

    public void cancel(String reason) {
        transition(ActionType.CANCEL);
        this.cancelReason = reason;
    }

    public Set<ActionType> availableActions() {
        Set<ActionType> result = EnumSet.noneOf(ActionType.class);
        for (ActionType a : ActionType.values()) {
            if (a.isAllowedFrom(status)) {
                result.add(a);
            }
        }
        return result;
    }

    public boolean isOwnedBy(String actorId) {
        return applicantId.equals(actorId);
    }

    private void transition(ActionType action) {
        if (!action.isAllowedFrom(status)) {
            throw new ActionNotAllowedException(action, status);
        }
        this.status = action.target();
    }

    public UUID getId() { return id; }
    public long getVersion() { return version; }
    public LoanStatus getStatus() { return status; }
    public String getApplicantId() { return applicantId; }
    public String getFullName() { return fullName; }
    public LocalDate getBirthDate() { return birthDate; }
    public BigDecimal getMonthlyIncome() { return monthlyIncome; }
    public String getEmployerName() { return employerName; }
    public List<String> getDocumentIds() { return List.copyOf(documentIds); }
    public Instant getConfirmedAt() { return confirmedAt; }
    public String getCancelReason() { return cancelReason; }
}
```

`src/main/java/com/example/loan/domain/ActionAccepted.java`

```java
package com.example.loan.domain;

import java.util.Map;
import java.util.UUID;

/** Published inside the business transaction; Spring Modulith stores it in the publication log. */
public record ActionAccepted(UUID eventId, UUID applicationId, ActionType action,
                             LoanStatus newStatus, Map<String, Object> workflowVariables) {
}
```

### Application: payload ต่อ action

`ActionData` เป็น sealed interface ที่ list ทุก payload ไว้ที่เดียว เพิ่ม action ใหม่แล้ว compiler จะบังคับให้เพิ่มใน `permits` ด้วย ส่วน record แต่ละตัวถือ Bean Validation ของตัวเอง

`src/main/java/com/example/loan/application/command/ActionData.java`

```java
package com.example.loan.application.command;

/** Closed catalogue of action payloads. A new action needs a new record here and a handler. */
public sealed interface ActionData
        permits PersonalInfoData, IncomeData, DocumentsData, ConfirmData, CancelData {
}
```

`src/main/java/com/example/loan/application/command/IncomeData.java`

```java
package com.example.loan.application.command;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record IncomeData(
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal monthlyIncome,
        @NotBlank @Size(max = 200) String employerName) implements ActionData {
}
```

`src/main/java/com/example/loan/application/command/DocumentsData.java`

```java
package com.example.loan.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record DocumentsData(
        @NotEmpty @Size(max = 20) List<@NotBlank String> documentIds) implements ActionData {
}
```

`src/main/java/com/example/loan/application/command/ConfirmData.java`

```java
package com.example.loan.application.command;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

public record ConfirmData(@NotNull @AssertTrue Boolean termsAccepted) implements ActionData {
}
```

### Application: handler contract และ registry

handler หนึ่งตัวต่อ action บอกว่า payload type คืออะไร role ไหนทำได้ และแก้ aggregate อย่างไร registry ทำ fail-fast ตอน startup ถ้ามี `ActionType` ที่ไม่มี handler หรือมี handler ซ้ำ application จะไม่ start **[Measured]**

`src/main/java/com/example/loan/application/ActionHandler.java`

```java
package com.example.loan.application;

import com.example.loan.application.command.ActionData;
import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;

import java.util.Map;
import java.util.Set;

/**
 * One implementation per action. The registry indexes handlers by {@link #action()}.
 *
 * @param <D> the payload type bound from the "data" member of the request
 */
public interface ActionHandler<D extends ActionData> {

    ActionType action();

    Class<D> dataType();

    /** Role-level rule, checked before the payload is bound. */
    Set<String> allowedRoles();

    /** Mutates the aggregate and returns the variables to hand to the workflow (empty if none). */
    Map<String, Object> handle(LoanApplication application, D data, Actor actor);

    default Map<String, Object> handleUntyped(LoanApplication application, ActionData data, Actor actor) {
        return handle(application, dataType().cast(data), actor);
    }
}
```

`src/main/java/com/example/loan/application/ActionHandlerRegistry.java`

```java
package com.example.loan.application;

import com.example.loan.domain.ActionType;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

@Component
public class ActionHandlerRegistry {

    private final Map<ActionType, ActionHandler<?>> handlers = new EnumMap<>(ActionType.class);

    public ActionHandlerRegistry(List<ActionHandler<?>> all) {
        for (ActionHandler<?> h : all) {
            ActionHandler<?> previous = handlers.put(h.action(), h);
            if (previous != null) {
                throw new IllegalStateException("Two handlers for " + h.action() + ": "
                        + previous.getClass().getName() + ", " + h.getClass().getName());
            }
        }
        List<ActionType> missing = Arrays.stream(ActionType.values()).filter(a -> !handlers.containsKey(a)).toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("No handler for actions " + missing);
        }
    }

    public ActionHandler<?> resolve(String actionName) {
        ActionType type;
        try {
            type = ActionType.valueOf(actionName);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new UnknownActionException(actionName, supportedActions());
        }
        return handlers.get(type);
    }

    public ActionHandler<?> get(ActionType type) {
        return handlers.get(type);
    }

    public Set<String> supportedActions() {
        Set<String> names = new TreeSet<>();
        handlers.keySet().forEach(a -> names.add(a.name()));
        return names;
    }
}
```

ตัวอย่าง handler ที่ส่งตัวแปรให้ workflow ส่งเฉพาะที่ process ต้องใช้ route ข้อมูลเต็มยังอยู่ใน database ของ API

`src/main/java/com/example/loan/application/handler/ConfirmHandler.java`

```java
package com.example.loan.application.handler;

import com.example.loan.application.ActionHandler;
import com.example.loan.application.Actor;
import com.example.loan.application.Roles;
import com.example.loan.application.command.ConfirmData;
import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.Set;

@Component
class ConfirmHandler implements ActionHandler<ConfirmData> {
    private final Clock clock;

    ConfirmHandler(Clock clock) {
        this.clock = clock;
    }

    public ActionType action() { return ActionType.CONFIRM; }
    public Class<ConfirmData> dataType() { return ConfirmData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.APPLICANT); }

    public Map<String, Object> handle(LoanApplication app, ConfirmData d, Actor actor) {
        app.confirm(clock.instant());
        // only what the process needs to route; the full application stays in the API database
        return Map.of("applicationId", app.getId().toString(),
                "monthlyIncome", app.getMonthlyIncome());
    }
}
```

`src/main/java/com/example/loan/application/handler/CancelHandler.java`

```java
package com.example.loan.application.handler;

import com.example.loan.application.ActionHandler;
import com.example.loan.application.Actor;
import com.example.loan.application.Roles;
import com.example.loan.application.command.CancelData;
import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
class CancelHandler implements ActionHandler<CancelData> {
    public ActionType action() { return ActionType.CANCEL; }
    public Class<CancelData> dataType() { return CancelData.class; }
    public Set<String> allowedRoles() { return Set.of(Roles.APPLICANT, Roles.OFFICER); }

    public Map<String, Object> handle(LoanApplication app, CancelData d, Actor actor) {
        app.cancel(d.reason());
        return Map.of("cancelledBy", actor.id());
    }
}
```

### Application: phase 2 binding

นี่คือหัวใจของ Option B Spring Boot auto-configure `JsonMapper` ให้ ([Spring Boot JSON](https://docs.spring.io/spring-boot/reference/features/json.html)) **[Official]** reader สร้าง copy ที่เข้มกว่าด้วย `rebuild()` เพราะ Jackson 3 ปิด `FAIL_ON_UNKNOWN_PROPERTIES` เป็น default ([Migrating to Jackson 3](https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md)) **[Official]** ถ้าไม่ทำ client ที่ส่ง `documentIds` มาพร้อม `SUBMIT_INCOME` จะได้ 200 และ field นั้นหายเงียบ **[Measured]** การเปิดแค่ใน copy นี้ทำให้ส่วนอื่นของแอปไม่กระทบ

`src/main/java/com/example/loan/application/ActionPayloadReader.java`

```java
package com.example.loan.application;

import com.example.loan.application.InvalidPayloadException.FieldProblem;
import com.example.loan.application.command.ActionData;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Second phase of Option B: bind "data" to the type the action expects, then run Bean Validation.
 * Uses a strict copy of the Boot-configured mapper so a field that belongs to another action is rejected
 * instead of silently ignored (Jackson 3 has FAIL_ON_UNKNOWN_PROPERTIES disabled by default).
 */
@Component
public class ActionPayloadReader {

    private final JsonMapper strictMapper;
    private final Validator validator;

    public ActionPayloadReader(JsonMapper jsonMapper, Validator validator) {
        this.strictMapper = jsonMapper.rebuild()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .build();
        this.validator = validator;
    }

    public <D extends ActionData> D read(JsonNode data, Class<D> type) {
        if (data == null || data.isNull() || data.isMissingNode()) {
            data = strictMapper.createObjectNode();
        }
        if (!data.isObject()) {
            throw new InvalidPayloadException(List.of(new FieldProblem("/data", "must be a JSON object")));
        }
        D value;
        try {
            value = strictMapper.treeToValue(data, type);
        } catch (JacksonException e) {
            throw new InvalidPayloadException(List.of(new FieldProblem(pointerOf(e), e.getOriginalMessage())));
        }
        Set<ConstraintViolation<D>> violations = validator.validate(value);
        if (!violations.isEmpty()) {
            throw new InvalidPayloadException(violations.stream()
                    .map(v -> new FieldProblem(pointerOf(v.getPropertyPath()), v.getMessage()))
                    .sorted(Comparator.comparing(FieldProblem::pointer))
                    .toList());
        }
        return value;
    }

    static String pointerOf(JacksonException e) {
        StringBuilder sb = new StringBuilder("/data");
        for (JacksonException.Reference ref : e.getPath()) {
            if (ref.getPropertyName() != null) {
                sb.append('/').append(escape(ref.getPropertyName()));
            } else if (ref.getIndex() >= 0) {
                sb.append('/').append(ref.getIndex());
            }
        }
        return sb.toString();
    }

    static String pointerOf(Path path) {
        StringBuilder sb = new StringBuilder("/data");
        for (Path.Node node : path) {
            if (node.getIndex() != null) {
                sb.append('/').append(node.getIndex());
            } else if (node.getKey() != null) {
                sb.append('/').append(escape(String.valueOf(node.getKey())));
            }
            if (node.getKind() != ElementKind.CONTAINER_ELEMENT && node.getName() != null) {
                sb.append('/').append(escape(node.getName()));
            }
        }
        return sb.toString();
    }

    private static String escape(String token) {
        return token.replace("~", "~0").replace("/", "~1");
    }
}
```

### Application: idempotency

fingerprint hash ทั้ง body ด้วย key ที่เรียงแล้ว (`JsonNodeFeature.WRITE_PROPERTIES_SORTED`) body เดิมที่สลับลำดับ key ถือว่าเหมือนกัน **[Measured]** draft-09 ให้ resource ตอบ 422 เมื่อ key ซ้ำแต่ payload ต่าง (SHOULD) และ 409 เมื่อ request แรกยังทำงานอยู่ (SHOULD) **[Official]**

`src/main/java/com/example/loan/application/RequestFingerprint.java`

```java
package com.example.loan.application;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** SHA-256 of the request body with object keys sorted, so {"a":1,"b":2} and {"b":2,"a":1} hash the same. */
@Component
public class RequestFingerprint {

    private final JsonMapper canonical;

    public RequestFingerprint(JsonMapper jsonMapper) {
        this.canonical = jsonMapper.rebuild().enable(JsonNodeFeature.WRITE_PROPERTIES_SORTED).build();
    }

    public String of(JsonNode body) {
        byte[] json = canonical.writeValueAsBytes(body);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public String ofText(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
```

record ถูก persist ใน transaction เดียวกับ business change "state เปลี่ยน" และ "จำ response" จึง commit หรือ rollback ไปด้วยกัน

`src/main/java/com/example/loan/application/IdempotencyStore.java`

```java
package com.example.loan.application;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.Optional;

/**
 * Stores the response of a successful action in the SAME transaction as the business change,
 * so "state changed" and "response remembered" commit or roll back together.
 * A concurrent request with the same key fails on the primary key at flush -> 409 (see ApiExceptionHandler).
 */
@Component
public class IdempotencyStore {

    private final EntityManager em;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public IdempotencyStore(EntityManager em, JsonMapper jsonMapper, Clock clock) {
        this.em = em;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    public Optional<LoanApplicationView> replay(String scopeKey, String requestHash) {
        IdempotencyRecord rec = em.find(IdempotencyRecord.class, scopeKey);
        if (rec == null) {
            return Optional.empty();
        }
        if (!rec.getRequestHash().equals(requestHash)) {
            throw new IdempotencyKeyReusedException();
        }
        return Optional.of(jsonMapper.readValue(rec.getResponseBody(), LoanApplicationView.class));
    }

    public void remember(String scopeKey, String requestHash, LoanApplicationView view) {
        em.persist(new IdempotencyRecord(scopeKey, requestHash, jsonMapper.writeValueAsString(view), clock.instant()));
        em.flush();
    }
}
```

`src/main/java/com/example/loan/application/IdempotencyRecord.java`

```java
package com.example.loan.application;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "idempotency_record")
public class IdempotencyRecord {

    /** SHA-256 of actor + application id + Idempotency-Key: the key is scoped, not global. */
    @Id
    @Column(length = 64)
    private String scopeKey;

    @Column(nullable = false, length = 64)
    private String requestHash;

    @Lob
    @Column(nullable = false)
    private String responseBody;

    @Column(nullable = false)
    private Instant createdAt;

    protected IdempotencyRecord() {
    }

    public IdempotencyRecord(String scopeKey, String requestHash, String responseBody, Instant createdAt) {
        this.scopeKey = scopeKey;
        this.requestHash = requestHash;
        this.responseBody = responseBody;
        this.createdAt = createdAt;
    }

    public String getRequestHash() { return requestHash; }
    public String getResponseBody() { return responseBody; }
    public Instant getCreatedAt() { return createdAt; }
}
```

### Application: If-Match

RFC 9110 กำหนดให้ `If-Match` ใช้ strong comparison **[Official]** weak tag (`W/"3"`) จึงไม่ match เลย ส่วน `*` match ทุก version **[Measured]**

`src/main/java/com/example/loan/application/VersionPrecondition.java`

```java
package com.example.loan.application;

import java.util.HashSet;
import java.util.Set;

/**
 * Parsed If-Match. ETags are strong and carry the JPA @Version, e.g. "3".
 * RFC 9110 If-Match uses strong comparison, so weak tags (W/"3") never match.
 */
public record VersionPrecondition(boolean any, Set<Long> versions) {

    public static VersionPrecondition parseIfMatch(String header) {
        String value = header.trim();
        if (value.equals("*")) {
            return new VersionPrecondition(true, Set.of());
        }
        Set<Long> versions = new HashSet<>();
        for (String raw : value.split(",")) {
            String tag = raw.trim();
            if (tag.length() >= 2 && tag.startsWith("\"") && tag.endsWith("\"")) {
                try {
                    versions.add(Long.parseLong(tag.substring(1, tag.length() - 1)));
                } catch (NumberFormatException ignored) {
                    // an ETag we never issued: cannot match
                }
            }
        }
        return new VersionPrecondition(false, Set.copyOf(versions));
    }

    public boolean matches(long currentVersion) {
        return any || versions.contains(currentVersion);
    }

    public static String etagOf(long version) {
        return "\"" + version + "\"";
    }
}
```

### Application: pipeline

ไฟล์นี้คือ pipeline ทั้งหมดตามบทก่อน comment ใส่เลขขั้นไว้ให้ตามได้

`src/main/java/com/example/loan/application/LoanApplicationService.java`

```java
package com.example.loan.application;

import com.example.loan.application.command.ActionData;
import com.example.loan.domain.ActionAccepted;
import com.example.loan.domain.LoanApplication;
import com.example.loan.domain.LoanApplicationOpened;
import com.example.loan.domain.LoanApplicationRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The Option B pipeline in one place. Order matters:
 * resolve action -> role check -> bind + validate data -> idempotency replay ->
 * load + visibility -> If-Match -> state transition (domain) -> flush (@Version) ->
 * publish event (outbox) -> remember response.
 */
@Service
public class LoanApplicationService {

    private final LoanApplicationRepository repository;
    private final ActionHandlerRegistry registry;
    private final ActionPayloadReader payloadReader;
    private final IdempotencyStore idempotencyStore;
    private final RequestFingerprint fingerprint;
    private final LoanApplicationViewAssembler assembler;
    private final ApplicationEventPublisher events;

    public LoanApplicationService(LoanApplicationRepository repository, ActionHandlerRegistry registry,
                                  ActionPayloadReader payloadReader, IdempotencyStore idempotencyStore,
                                  RequestFingerprint fingerprint, LoanApplicationViewAssembler assembler,
                                  ApplicationEventPublisher events) {
        this.repository = repository;
        this.registry = registry;
        this.payloadReader = payloadReader;
        this.idempotencyStore = idempotencyStore;
        this.fingerprint = fingerprint;
        this.assembler = assembler;
        this.events = events;
    }

    @Transactional
    public LoanApplicationView open(Actor actor) {
        LoanApplication app = repository.saveAndFlush(LoanApplication.open(UUID.randomUUID(), actor.id()));
        events.publishEvent(new LoanApplicationOpened(app.getId(), app.getApplicantId()));
        return assembler.toView(app, actor);
    }

    @Transactional(readOnly = true)
    public LoanApplicationView get(UUID id, Actor actor) {
        return assembler.toView(loadVisible(id, actor), actor);
    }

    public record ActionResult(LoanApplicationView view, boolean replayed) {
    }

    @Transactional
    public ActionResult execute(ActionCommand cmd) {
        // 1. which action? (400 unknown-action)
        ActionHandler<?> handler = registry.resolve(cmd.action());
        // 2. may this kind of caller do this action at all? (403) -- before we reveal validation rules
        if (!cmd.actor().hasAnyRole(handler.allowedRoles())) {
            throw new ActionForbiddenException(cmd.action());
        }
        // 3. bind "data" to the action's own type and validate (400 invalid-payload)
        ActionData data = payloadReader.read(cmd.data(), handler.dataType());

        // 4. same key + same payload -> replay the stored response; different payload -> 422
        String scopeKey = fingerprint.ofText(cmd.actor().id() + "\n" + cmd.applicationId() + "\n" + cmd.idempotencyKey());
        Optional<LoanApplicationView> replay = idempotencyStore.replay(scopeKey, cmd.requestHash());
        if (replay.isPresent()) {
            return new ActionResult(replay.get(), true);
        }

        // 5. load; applicants only see their own applications (404, not 403, to avoid leaking ids)
        LoanApplication app = loadVisible(cmd.applicationId(), cmd.actor());
        // 6. lost-update protection (412)
        if (!cmd.ifMatch().matches(app.getVersion())) {
            throw new PreconditionFailedException(app.getVersion());
        }
        // 7. the domain enforces the transition table (409 action-not-allowed)
        Map<String, Object> workflowVariables = handler.handleUntyped(app, data, cmd.actor());
        // 8. flush now so @Version is bumped (and checked) before we build the ETag
        app = repository.saveAndFlush(app);

        // 9. recorded in the Spring Modulith publication log in this transaction; relayed after commit
        events.publishEvent(new ActionAccepted(UUID.randomUUID(), app.getId(), handler.action(),
                app.getStatus(), workflowVariables));

        LoanApplicationView view = assembler.toView(app, cmd.actor());
        idempotencyStore.remember(scopeKey, cmd.requestHash(), view);
        return new ActionResult(view, false);
    }

    private LoanApplication loadVisible(UUID id, Actor actor) {
        LoanApplication app = repository.findById(id).orElseThrow(() -> new LoanApplicationNotFoundException(id));
        if (!actor.hasRole(Roles.OFFICER) && !app.isOwnedBy(actor.id())) {
            throw new LoanApplicationNotFoundException(id);
        }
        return app;
    }
}
```

`src/main/java/com/example/loan/application/LoanApplicationViewAssembler.java`

```java
package com.example.loan.application;

import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanApplication;
import org.springframework.stereotype.Component;

import java.util.List;

/** allowedActions = transitions open in the current status AND permitted for this actor. */
@Component
public class LoanApplicationViewAssembler {

    private final ActionHandlerRegistry registry;

    public LoanApplicationViewAssembler(ActionHandlerRegistry registry) {
        this.registry = registry;
    }

    public LoanApplicationView toView(LoanApplication app, Actor actor) {
        String href = "/loan-applications/" + app.getId() + "/actions";
        List<AllowedAction> allowed = app.availableActions().stream()
                .filter(a -> actor.hasAnyRole(registry.get(a).allowedRoles()))
                .map(ActionType::name)
                .map(name -> new AllowedAction(name, "POST", href))
                .toList();
        return new LoanApplicationView(app.getId(), app.getStatus(), app.getVersion(),
                app.getFullName(), app.getBirthDate(), app.getMonthlyIncome(), app.getEmployerName(),
                app.getDocumentIds(), app.getConfirmedAt(), allowed);
    }
}
```

### API: envelope, controller, error mapping

envelope เก็บ `data` เป็น `JsonNode` เพื่อเลื่อนการ bind ไปจนรู้ action

`src/main/java/com/example/loan/api/ActionRequest.java`

```java
package com.example.loan.api;

import jakarta.validation.constraints.NotBlank;
import tools.jackson.databind.JsonNode;

/**
 * First phase of Option B: only the envelope is typed. "data" stays a JsonNode until the action is known.
 * Example: {"action":"SUBMIT_INCOME","data":{"monthlyIncome":55000,"employerName":"ACME"}}
 */
public record ActionRequest(@NotBlank String action, JsonNode data) {
}
```

controller ไม่มี `@Validated` ที่ระดับ class โดยตั้งใจ เพราะถ้ามี Spring จะ validate header ผ่าน AOP proxy แล้วโยน `ConstraintViolationException` ที่ไม่มี handler ไหนรับ (ใน test กลายเป็น ServletException ไม่ใช่ 400) พอเอาออก Spring MVC ใช้ built-in method validation และโยน `HandlerMethodValidationException` แทน **[Measured]** ตรงกับ docs ของ Spring Framework ที่บอกว่าถ้าจะใช้ built-in support ต้อง "remove the class level @Validated annotation from the controller" ([Validation](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-validation.html)) **[Official]**

`src/main/java/com/example/loan/api/LoanApplicationController.java`

```java
package com.example.loan.api;

import com.example.loan.application.ActionCommand;
import com.example.loan.application.Actor;
import com.example.loan.application.LoanApplicationService;
import com.example.loan.application.LoanApplicationService.ActionResult;
import com.example.loan.application.LoanApplicationView;
import com.example.loan.application.RequestFingerprint;
import com.example.loan.application.VersionPrecondition;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/loan-applications")
class LoanApplicationController {

    private final LoanApplicationService service;
    private final RequestFingerprint fingerprint;
    private final JsonMapper jsonMapper;

    LoanApplicationController(LoanApplicationService service, RequestFingerprint fingerprint, JsonMapper jsonMapper) {
        this.service = service;
        this.fingerprint = fingerprint;
        this.jsonMapper = jsonMapper;
    }

    @PostMapping
    ResponseEntity<LoanApplicationView> open(Authentication auth, UriComponentsBuilder uri) {
        LoanApplicationView view = service.open(actorOf(auth));
        return ResponseEntity.created(uri.path("/loan-applications/{id}").build(view.id()))
                .eTag(VersionPrecondition.etagOf(view.version()))
                .body(view);
    }

    @GetMapping("/{id}")
    ResponseEntity<LoanApplicationView> get(@PathVariable UUID id, Authentication auth) {
        LoanApplicationView view = service.get(id, actorOf(auth));
        return ResponseEntity.ok().eTag(VersionPrecondition.etagOf(view.version())).body(view);
    }

    /** Option B: one endpoint, the action is named in the body. */
    @PostMapping("/{id}/actions")
    ResponseEntity<LoanApplicationView> act(
            @PathVariable UUID id,
            @RequestHeader(name = "If-Match", required = false) String ifMatch,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[A-Za-z0-9_\\-:.]{8,128}") String idempotencyKey,
            @Valid @RequestBody ActionRequest body,
            Authentication auth) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PreconditionRequiredException();
        }
        ActionCommand cmd = new ActionCommand(id, body.action(), body.data(),
                VersionPrecondition.parseIfMatch(ifMatch), idempotencyKey,
                fingerprint.of(jsonMapper.valueToTree(body)), actorOf(auth));
        ActionResult result = service.execute(cmd);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                .eTag(VersionPrecondition.etagOf(result.view().version()));
        if (result.replayed()) {
            response.header("Idempotent-Replayed", "true"); // project convention, not part of the IETF draft
        }
        return response.body(result.view());
    }

    private static Actor actorOf(Authentication auth) {
        Set<String> roles = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .collect(Collectors.toUnmodifiableSet());
        return new Actor(auth.getName(), roles);
    }
}
```

handler ของ `HandlerMethodValidationException` ต้องรองรับทั้ง body และ header เพราะเมื่อ method มี constraint บน parameter โดยตรง (`@Pattern` บน `Idempotency-Key`) error ของ `@Valid @RequestBody` ก็มาทางนี้ด้วย ไม่ใช่ `MethodArgumentNotValidException` **[Measured]** docs เขียนกว้างๆ ว่า method validation "supersedes" การ validate ราย parameter แต่ไม่ได้ระบุ `@RequestBody` ตรงๆ **[Official]**

`src/main/java/com/example/loan/api/ApiExceptionHandler.java`

```java
package com.example.loan.api;

import com.example.loan.application.ActionForbiddenException;
import com.example.loan.application.IdempotencyKeyReusedException;
import com.example.loan.application.InvalidPayloadException;
import com.example.loan.application.LoanApplicationNotFoundException;
import com.example.loan.application.PreconditionFailedException;
import com.example.loan.application.UnknownActionException;
import com.example.loan.application.VersionPrecondition;
import com.example.loan.domain.ActionNotAllowedException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Every error is RFC 9457 application/problem+json with a stable "type". */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unknownAction(UnknownActionException e) {
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, ProblemTypes.UNKNOWN_ACTION, "Unknown action", e.getMessage());
        p.setProperty("supportedActions", e.supportedActions());
        return ResponseEntity.of(p).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> invalidPayload(InvalidPayloadException e) {
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, ProblemTypes.INVALID_PAYLOAD, "Invalid request payload", e.getMessage());
        p.setProperty("errors", e.problems());
        return ResponseEntity.of(p).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notAllowed(ActionNotAllowedException e) {
        ProblemDetail p = problem(HttpStatus.CONFLICT, ProblemTypes.ACTION_NOT_ALLOWED, "Action not allowed in current status", e.getMessage());
        p.setProperty("action", e.action());
        p.setProperty("currentStatus", e.currentStatus());
        return ResponseEntity.of(p).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> forbidden(ActionForbiddenException e) {
        return ResponseEntity.of(problem(HttpStatus.FORBIDDEN, ProblemTypes.FORBIDDEN_ACTION, "Forbidden", e.getMessage())).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notFound(LoanApplicationNotFoundException e) {
        return ResponseEntity.of(problem(HttpStatus.NOT_FOUND, ProblemTypes.NOT_FOUND, "Not found", e.getMessage())).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> preconditionRequired(PreconditionRequiredException e) {
        return ResponseEntity.of(problem(HttpStatus.PRECONDITION_REQUIRED, ProblemTypes.PRECONDITION_REQUIRED, "Precondition required", e.getMessage())).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> stale(PreconditionFailedException e) {
        ProblemDetail p = problem(HttpStatus.PRECONDITION_FAILED, ProblemTypes.STALE_VERSION, "Stale version", e.getMessage());
        return ResponseEntity.of(p).eTag(VersionPrecondition.etagOf(e.currentVersion())).build();
    }

    /** Another request changed the row between our read and our UPDATE ... WHERE version = ? */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> lostRace(OptimisticLockingFailureException e) {
        return ResponseEntity.of(problem(HttpStatus.PRECONDITION_FAILED, ProblemTypes.STALE_VERSION, "Stale version",
                "The application was changed by another request; GET it again and retry")).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> keyReused(IdempotencyKeyReusedException e) {
        return ResponseEntity.of(problem(HttpStatus.UNPROCESSABLE_CONTENT, ProblemTypes.IDEMPOTENCY_KEY_REUSED, "Idempotency key reused", e.getMessage())).build();
    }

    /** Two requests with the same Idempotency-Key raced; the loser hits the primary key of idempotency_record. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> concurrent(DataIntegrityViolationException e) {
        return ResponseEntity.of(problem(HttpStatus.CONFLICT, ProblemTypes.CONCURRENT_REQUEST, "Concurrent request",
                "A request with the same Idempotency-Key is being processed; retry later")).build();
    }

    /**
     * Built-in MVC method validation (Spring 6.1+). Because act() has a constraint directly on a parameter
     * (@Pattern on Idempotency-Key), errors of @Valid @RequestBody also arrive here, not as
     * MethodArgumentNotValidException. Body errors get a JSON Pointer, header errors get the header name.
     */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex, HttpHeaders headers,
                                                                            HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = new ArrayList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            RequestHeader header = result.getMethodParameter().getParameterAnnotation(RequestHeader.class);
            if (result instanceof ParameterErrors pe) {
                pe.getFieldErrors().forEach(fe -> errors.add(Map.of(
                        "pointer", "/" + fe.getField().replace('.', '/'),
                        "detail", String.valueOf(fe.getDefaultMessage()))));
            } else {
                String name = header != null ? header.name() : result.getMethodParameter().getParameterName();
                result.getResolvableErrors().forEach(err -> errors.add(Map.of(
                        header != null ? "header" : "parameter", String.valueOf(name),
                        "detail", String.valueOf(err.getDefaultMessage()))));
            }
        }
        return ResponseEntity.of(invalid(errors)).build();
    }

    /** Raised instead of the above when no parameter of the method carries a direct constraint. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> Map.of("pointer", "/" + fe.getField().replace('.', '/'),
                        "detail", String.valueOf(fe.getDefaultMessage())))
                .toList();
        return ResponseEntity.of(invalid(errors)).build();
    }

    private static ProblemDetail invalid(List<Map<String, String>> errors) {
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, ProblemTypes.INVALID_PAYLOAD, "Invalid request", "Request is invalid");
        p.setProperty("errors", errors);
        return p;
    }

    private static ProblemDetail problem(HttpStatus status, URI type, String title, String detail) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
        p.setType(type);
        p.setTitle(title);
        return p;
    }
}
```

### Security

URL rule ให้แค่ระดับ "ใครเรียก endpoint นี้ได้" rule ราย action อยู่ใน `ActionHandler.allowedRoles()` เพราะ Spring Security เช็คได้แค่ path **[Official]** เรื่อง matcher docs ขัดกันเอง: migration guide บอกว่า Spring Security 7 จะใช้ `PathPatternRequestMatcher` เป็น default ([Migration to 7](https://docs.spring.io/spring-security/reference/6.5/migration-7/web.html)) แต่หน้า Authorize HTTP Requests ของ 7.2 ยังเขียนว่า "Ant is the default language" **[Official]** วัดแล้ว `requestMatchers(String)` บน Boot 4.1.3 สร้าง `PathPatternRequestMatcher` ทุกตัว **[Measured]** ส่วน error page ใช้ `dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()` ตามที่ docs แนะนำให้ permit `ERROR` dispatch ([Authorize HTTP Requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)) **[Official]** แทนการ permit path `/error`

`src/main/java/com/example/loan/config/SecurityConfig.java`

```java
package com.example.loan.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * URL rules can only see the path, so with Option B every action shares one rule here.
 * The per-action rule lives in ActionHandler.allowedRoles(), checked after the body is parsed.
 * Demo uses HTTP Basic; production would use oauth2ResourceServer(jwt).
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/loan-applications").hasRole("APPLICANT")
                        .requestMatchers(HttpMethod.GET, "/loan-applications/*").hasAnyRole("APPLICANT", "OFFICER")
                        .requestMatchers(HttpMethod.POST, "/loan-applications/*/actions").hasAnyRole("APPLICANT", "OFFICER")
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .anyRequest().denyAll())
                .httpBasic(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }
}
```

### Camunda adapter และ outbox relay

port อยู่ใน application ส่วน adapter ใช้ `CamundaClient` จาก starter publish เป็น fire-and-forget และ message จะอยู่ใน buffer ตาม TTL ถ้า process ยังไม่รอ ([Camunda 8 Messages](https://docs.camunda.io/docs/components/concepts/messages/)) **[Official]** `messageId` ทำให้ message ซ้ำถูกปฏิเสธเฉพาะตอนที่ตัวแรกยังอยู่ใน buffer **[Official]**

`src/main/java/com/example/loan/application/port/WorkflowPort.java`

```java
package com.example.loan.application.port;

import java.util.Map;
import java.util.UUID;

/** What the application needs from the workflow engine. The Camunda adapter implements it. */
public interface WorkflowPort {

    void startLoanProcess(UUID applicationId, Map<String, Object> variables);

    void publishMessage(String messageName, UUID correlationKey, UUID messageId, Map<String, Object> variables);
}
```

`src/main/java/com/example/loan/adapter/camunda/CamundaWorkflowAdapter.java`

```java
package com.example.loan.adapter.camunda;

import com.example.loan.application.port.WorkflowPort;
import io.camunda.client.CamundaClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "camunda.client.enabled", havingValue = "true", matchIfMissing = true)
class CamundaWorkflowAdapter implements WorkflowPort {

    static final String PROCESS_ID = "loan-application";

    private final CamundaClient client;

    CamundaWorkflowAdapter(CamundaClient client) {
        this.client = client;
    }

    @Override
    public void startLoanProcess(UUID applicationId, Map<String, Object> variables) {
        client.newCreateInstanceCommand()
                .bpmnProcessId(PROCESS_ID)
                .latestVersion()
                .businessId(applicationId.toString())
                .variables(variables)
                .requestTimeout(Duration.ofSeconds(10))
                .send()
                .join();
    }

    @Override
    public void publishMessage(String messageName, UUID correlationKey, UUID messageId, Map<String, Object> variables) {
        client.newPublishMessageCommand()
                .messageName(messageName)
                .correlationKey(correlationKey.toString())
                .messageId(messageId.toString())       // duplicate publish is rejected while the first is buffered
                .timeToLive(Duration.ofHours(1))       // buffered if the process is not yet waiting
                .variables(variables)
                .requestTimeout(Duration.ofSeconds(10))
                .send()
                .join();
    }
}
```

client 8.10.0 มี `businessId(String)` ทั้งใน create instance และ publish message **[Measured]** (ตรวจด้วย `javap`) แต่ uniqueness ของ business ID เป็น opt-in: ต้องเปิด `camunda.process-instance-creation.business-id-uniqueness-enabled` ที่ cluster (Self-Managed) หรือใน Camunda Hub (SaaS) เมื่อเปิดแล้ว การสร้าง root instance ซ้ำที่ยัง active จะถูกปฏิเสธด้วย `ALREADY_EXISTS` (HTTP 409) ([Process instance creation](https://docs.camunda.io/docs/components/concepts/process-instance-creation/)) **[Official]** เพราะ listener เป็น at-least-once ควรเปิด flag นี้และให้ `startLoanProcess` ถือ `ALREADY_EXISTS` เป็นความสำเร็จ reference project ยังไม่ได้เขียนส่วนนี้เพราะวัดกับ broker จริงไม่ได้ **[Inference]**

`src/main/java/com/example/loan/adapter/camunda/WorkflowEventRelay.java`

```java
package com.example.loan.adapter.camunda;

import com.example.loan.application.port.WorkflowPort;
import com.example.loan.domain.ActionAccepted;
import com.example.loan.domain.LoanApplicationOpened;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Runs after the business transaction commits (transactional outbox via the Spring Modulith publication log).
 * If Camunda is down the listener throws, the publication stays incomplete and can be resubmitted.
 */
@Component
class WorkflowEventRelay {

    static final String MSG_CONFIRMED = "loan-application-confirmed";
    static final String MSG_CANCELLED = "loan-application-cancelled";

    private final WorkflowPort workflow;

    WorkflowEventRelay(WorkflowPort workflow) {
        this.workflow = workflow;
    }

    @ApplicationModuleListener
    void on(LoanApplicationOpened event) {
        workflow.startLoanProcess(event.applicationId(), Map.of(
                "applicationId", event.applicationId().toString(),
                "applicantId", event.applicantId()));
    }

    @ApplicationModuleListener
    void on(ActionAccepted event) {
        if (!event.action().notifiesWorkflow()) {
            return;
        }
        String message = switch (event.action()) {
            case CONFIRM -> MSG_CONFIRMED;
            case CANCEL -> MSG_CANCELLED;
            default -> throw new IllegalStateException("No message for " + event.action());
        };
        workflow.publishMessage(message, event.applicationId(), event.eventId(), event.workflowVariables());
    }
}
```

`@ApplicationModuleListener` รันบน thread `task-1` โดยแอปไม่ได้ใส่ `@EnableAsync` เอง เพราะ auto-configuration ของ Spring Modulith มี `@EnableAsync` แบบ `@ConditionalOnMissingBean(AbstractAsyncConfiguration)` อยู่แล้ว **[Measured]** หน้า docs ของ Spring Modulith ไม่ได้เขียนเรื่องนี้ไว้ ข้อมูลนี้มาจาก bytecode และการวัดเท่านั้น ถ้าแอปมี async config ของตัวเอง ให้เช็คว่า listener ยัง async อยู่

event ที่ไป outbox ถูกเก็บเป็น JSON ทั้งก้อน รวม `workflowVariables` และข้อความอิสระอย่างเหตุผลที่ยกเลิก จึงยาวเกิน 255 ตัวอักษรได้ง่าย ต้องมี `META-INF/orm.xml` ตามบท "โครงสร้าง project" หรือสร้างตารางเองใน migration test `outboxStoresEventsLongerThan255Characters` ส่ง event ยาว 2,000 ตัวอักษร: ไม่มีไฟล์นี้ fail ที่ insert, มีไฟล์นี้ผ่าน **[Measured]** ช่องโหว่นี้เจอตอนให้ skill สร้าง project ตัวอย่างที่ event ยาวกว่าของ reference

---

## Test และผลที่วัดได้

reference project มี test 30 ตัวในสามระดับ: unit test ของ domain และ reader ที่ไม่ต้องใช้ Spring, `@SpringBootTest` + MockMvc สำหรับ contract และ `@SpringBootTest` สำหรับ outbox และ optimistic lock โดย mock `WorkflowPort` และตั้ง `camunda.client.enabled=false` ซึ่ง docs ระบุว่า "If disabled, the client bean is not created" ([Properties reference](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/properties-reference/)) **[Official]** adapter จึงต้องมี `@ConditionalOnProperty` คู่กัน แล้ว context ก็ start ได้โดยไม่ต้องมี broker **[Measured]**

| Test | พิสูจน์อะไร | ผล |
|---|---|---|
| `LoanApplicationTest` (4) | transition table: happy path, ข้าม step ไม่ได้, ส่ง step เดิมซ้ำได้, `CANCELLED` เป็น terminal | ผ่าน |
| `ActionPayloadReaderTest` (6) | field ของ action อื่นได้ `/data/documentIds`, type ผิดได้ `/data/monthlyIncome`, element ใน list ได้ `/data/documentIds/1`, ไม่มี `data` ถือเป็น `{}` | ผ่าน |
| `RequestFingerprintTest` (2) | ลำดับ key ไม่มีผลทุกระดับ, ค่าต่างได้ hash ต่าง | ผ่าน |
| `ActionHandlerRegistryTest` (2) | ไม่มี handler ทำให้ start ไม่ได้, `If-Match` strong comparison | ผ่าน |
| `LoanActionApiTest` (10) | happy path → `CONFIRMED` และ publish `loan-application-confirmed`, allowedActions ตาม role, 409, 400 สามแบบ, 428, 412, 400 key, replay, 422, 403, 404 | ผ่าน |
| `WorkflowOutboxTest` (3) | listener รันหลัง commit บน thread อื่น, listener ล้มแล้ว resubmit สำเร็จ, event ยาว 2,000 ตัวอักษรเก็บลง outbox ได้ | ผ่าน |
| `OptimisticLockTest` (1) | แพ้ race แล้วได้ `ObjectOptimisticLockingFailureException` | ผ่าน |
| `ConcurrencyAndSecurityTest` (2) | ยิงสอง request ที่ใช้ key และ `If-Match` เดียวกันพร้อมกัน 5 รอบ, ดู class ของ request matcher ที่ Spring Security 7 สร้าง | ผ่าน |

**สิ่งที่วัดได้และควรรู้ก่อน implement:**

| # | ข้อค้นพบ | ผลกระทบ |
|---|---|---|
| M1 | Boot `JsonMapper` default ignore unknown field ต้องใช้ copy ที่ `enable(FAIL_ON_UNKNOWN_PROPERTIES)` | ไม่ทำ = field ของ action อื่นหายเงียบ |
| M2 | Jackson หยุดที่ error แรก Bean Validation ยังไม่ได้รัน | client เห็น error ทีละรอบถ้าผิดทั้ง type และ rule |
| M3 | `@Validated` ที่ class → `ConstraintViolationException` จาก AOP ไม่ใช่ 400 | อย่าใส่ `@Validated` ที่ controller ใน Boot 4 (docs ก็บอกให้เอาออก **[Official]**) |
| M4 | มี constraint บน parameter → error ของ `@Valid @RequestBody` มาเป็น `HandlerMethodValidationException` | ต้อง override ทั้งสอง handler |
| M5 | `save()` แทน `saveAndFlush()` → response ได้ `ETag: "0"` ทั้งที่ DB เป็น version 1 | client จะได้ 412 ในครั้งถัดไป |
| M6 | ไม่ส่ง `Idempotency-Key` → ProblemDetail default ของ Spring ไม่มี `type` | ถ้าต้องการ `type` ให้ override `handleServletRequestBindingException` |
| M7 | listener ล้ม → publication `FAILED`, `resubmitIncompletePublicationsOlderThan(Duration.ZERO)` ส่งซ้ำสำเร็จ | ต้องมี job หรือ endpoint ภายในเรียก resubmit |
| M8 | lost race → `ObjectOptimisticLockingFailureException` (subclass ของ `OptimisticLockingFailureException`) | map ที่ parent type ก็พอ |
| M9 | `ResponseEntity<ProblemDetail>` ได้ `application/problem+json` และ `instance` เป็น path ของ request บน Framework 7.0.11 | docs ยืนยันว่าตั้งแต่ 7.1 `instance` จะไม่ถูกใส่เป็น path อีก **[Official]** ถ้า upgrade ให้ test ใหม่ |
| M10 | สอง request ที่ใช้ key และ `If-Match` เดียวกันพร้อมกัน: ตัวหนึ่ง 200 อีกตัวได้ `ObjectOptimisticLockingFailureException` ทั้ง 5 รอบ ไม่มีรอบไหนไปถึง primary key ของ `idempotency_record` | client ได้ 412 แทน 409 ให้ retry ด้วย key เดิมแล้วจะได้ replay (RFC 9110 §13.2.2 ก็ยกเว้นกรณีที่รู้ว่า request เดิมสำเร็จแล้ว **[Official]**) |
| M11 | `requestMatchers(String)` บน Spring Security 7 (Boot 4.1.3) สร้าง `PathPatternRequestMatcher` แม้ docs 7.2 ยังเขียนว่า Ant เป็น default | เขียน pattern ตาม syntax ของ `PathPattern` |
| M12 | Hibernate สร้าง `event_publication.serialized_event` ของ Modulith JPA เป็น `VARCHAR(255)` event 2,000 ตัวอักษร insert ไม่ได้ถ้าไม่มี `META-INF/orm.xml` และผ่านเมื่อมี | event ที่ยาวทำให้ action ตอบ 500 ต้องขยาย column ด้วย `orm.xml` หรือ migration |

---

## Recipe สำหรับ skill ที่จะ implement

บทนี้เขียนให้ skill หรือ agent ใช้เป็นขั้นตอน ไม่ต้องอ่านบทอื่นก็ทำตามได้

**เพิ่ม action ใหม่ (เช่น `WITHDRAW_DOCUMENTS`):**

ชั้น ActionType: เพิ่ม constant พร้อม `from`, `target` และ `notifiesWorkflow` ถ้าต้องมี status ใหม่ให้เพิ่มใน `LoanStatus` ด้วย
ชั้น Aggregate: เพิ่ม mutator ใน `LoanApplication` ที่เรียก `transition(ActionType.X)` เป็นบรรทัดแรก
ชั้น Payload: สร้าง record ใน `application/command` ใส่ Bean Validation แล้วเพิ่มใน `permits` ของ `ActionData`
ชั้น Handler: สร้าง `@Component` ที่ implement `ActionHandler<NewData>` กำหนด `allowedRoles()` และคืน workflow variables เฉพาะที่ process ต้องใช้
ชั้น Workflow: ถ้า `notifiesWorkflow = true` เพิ่ม case ใน `switch` ของ `WorkflowEventRelay` (ไม่เพิ่ม app จะโยน `IllegalStateException` ตอน relay)
ชั้น Test: เพิ่ม case ใน domain test (transition), reader test (pointer) และ API test (happy path + 409 + 403)

**Invariant ที่ต้องรักษา (MUST):**

| # | Invariant | ถ้าละเมิด |
|---|---|---|
| 1 | transition table อยู่ที่ `ActionType` ที่เดียว | `allowedActions` กับการบังคับใช้ไม่ตรงกัน |
| 2 | bind `data` ด้วย strict mapper หลังรู้ action เท่านั้น | field ของ action อื่นหายเงียบ |
| 3 | role check ก่อน data binding | คนไม่มีสิทธิ์ได้รู้ validation rule |
| 4 | idempotency replay ก่อน status check | retry หลัง timeout ได้ 409 แทน response เดิม |
| 5 | fingerprint ครอบทั้ง `action` และ `data` (draft ปล่อยวิธีคิด fingerprint ให้ resource ตัดสิน และเตือนว่าถ้าครอบแค่บางส่วน request ที่ต่างกันนอกส่วนนั้นจะถูกนับเป็น request เดียวกัน **[Official]**) | key เดียวกันใช้กับ action ต่างกันได้โดยไม่ถูกจับ |
| 6 | `saveAndFlush()` ก่อนสร้าง view | ETag ใน response ล้าหลัง DB |
| 7 | เก็บ idempotency record ใน transaction เดียวกับ business change | state เปลี่ยนแต่ไม่มี response ให้ replay หรือกลับกัน |
| 8 | เรียก Camunda หลัง commit ผ่าน outbox เท่านั้น | rollback แล้วแต่ process เดินไปแล้ว |
| 9 | ทุก error มี `type` คงที่ | client ต้อง parse `detail` |
| 10 | column `serialized_event` ของ outbox เป็น TEXT/CLOB (`META-INF/orm.xml` หรือ migration) | event ที่ยาวกว่า 255 ตัวอักษร insert ไม่ได้ action ตอบ 500 |

**Anti-pattern ที่ห้ามทำ:**

| ห้าม | เหตุผล |
|---|---|
| `@JsonTypeInfo` บน envelope แล้วให้ Jackson เลือก subtype เอง | role check จะเกิดหลัง bind เสมอ และ unknown action กลายเป็น Jackson error ที่ map เป็น `unknown-action` ยาก **[Inference]** |
| `PATCH {"status": "CONFIRMED"}` | client กลายเป็นคนตัดสิน transition ขัดกับ task-based command **[Official]** |
| เรียก `CamundaClient` ใน `@Transactional` ของ use case | engine เห็นผลก่อน commit, ถ้า rollback จะไม่มีทางถอน **[Inference]** |
| อ่าน status จาก Camunda เพื่อคิด `allowedActions` | Camunda 8 read API เป็น eventually consistent ให้ใช้ projection ของ API เอง **[Official]** (จากรายงานแรก) |
| ใส่ `@Validated` ที่ controller | ได้ `ConstraintViolationException` แทน 400 **[Measured]** |
| ใช้ `ObjectMapper` ของ Jackson 2 | Boot 4 ใช้ Jackson 3 (`tools.jackson.*`) เป็น default ส่วน Jackson 2 ยังใช้ได้ผ่าน `spring-boot-jackson2` และ `spring.jackson2.*` แต่ docs ระบุว่า deprecated และจะถูกเอาออก ([Spring Boot JSON](https://docs.spring.io/spring-boot/reference/features/json.html)) **[Official]** |

**Prompt สั้นสำหรับ skill:** "สร้าง Option B workflow API บน Spring Boot 4.1 ตาม reference-impl: endpoint `POST /{resource}/{id}/actions` กับ body `{action, data}`, transition table ใน enum, handler registry แบบ fail-fast, strict `JsonMapper` copy สำหรับ `data`, error เป็น RFC 9457 ที่มี `errors[].pointer`, `If-Match` บังคับ (428/412), `Idempotency-Key` บังคับ (422/409) และ Camunda ผ่าน Spring Modulith outbox พร้อม test 8 กลุ่มตามตาราง"

---

## ข้อจำกัดและ Open questions

**ยังไม่ได้ทดสอบกับ Camunda จริง:** adapter compile กับ client 8.10.0 แต่ test ใช้ mock `WorkflowPort` ยังไม่ได้วัดว่า `join()` โยน exception type ไหนเมื่อ broker ปฏิเสธ และยังไม่ได้ลองกับ Camunda Process Test หรือ Testcontainers **[Inference]**

**In-flight 409 ของ idempotency:** วัดแล้ว request ซ้ำที่ทำงานพร้อมกันแพ้ที่ `@Version` ของ aggregate ก่อนถึง primary key ของ `idempotency_record` ทุกครั้ง client จึงได้ 412 ไม่ใช่ 409 ที่ draft แนะนำ (SHOULD) **[Measured]** handler `DataIntegrityViolationException` → 409 ยังเก็บไว้เป็น safety net ถ้าต้องการตอบ 409 ตาม draft จริง ต้องบันทึกสถานะ "in progress" ใน transaction แยก (`REQUIRES_NEW`) ก่อนเริ่มงาน ยังไม่ได้ implement **[Inference]**

**Retention ของ `idempotency_record` และ publication log:** ยังไม่มี job ลบ record เก่า draft-09 ไม่ได้กำหนดอายุ key แต่บอกว่า resource SHOULD กำหนด expiration policy และ publish ไว้ใน documentation **[Official]** ส่วน Spring Modulith มี `spring.modulith.events.completion-mode` ที่เลือกได้ระหว่าง `UPDATE` (default), `DELETE` และ `ARCHIVE` และตั้งแต่ 2.2 มี status `ABANDONED` สำหรับ publication ที่เลิกส่งซ้ำ ([Spring Modulith Events](https://docs.spring.io/spring-modulith/reference/events.html)) **[Official]** ทั้งสองอย่างยังไม่ได้ลองใน reference project

**Production security:** demo ใช้ HTTP Basic และ `@WithMockUser`-style test ของจริงควรเป็น `oauth2ResourceServer(jwt)` และ map scope หรือ role จาก token เป็น `Actor` **[Inference]**

**Observability ราย action:** metric `http.server.requests` มี `uri` เดียวสำหรับทุก action ยังไม่ได้เพิ่ม tag `action` ผ่าน `DefaultServerRequestObservationConvention` ตามที่อธิบายในรายงาน A vs B **[Inference]**

**OpenAPI:** ยังไม่ได้สร้าง spec ของ `data` แบบ `oneOf` + discriminator สำหรับ envelope นี้ และยังไม่ได้ลอง springdoc กับ `JsonNode` field ถ้า contract-first สำคัญ ให้อ่านบท contract ในรายงาน A vs B ก่อน **[Inference]**

**แหล่งที่เปิดไม่ได้รอบนี้:** หน้า JEP ของ openjdk.org (403), javadoc ของ jackson-annotations 2.20 (404), หน้า Jira REST v3 (โหลดได้แต่ไม่มีเนื้อหา) ส่วน spec ของ Jakarta Validation และ Jakarta Persistence อ่านได้ไม่ถึงหัวข้อที่ต้องการ เรื่อง sealed class, record, `@Valid` cascade และ `@Version` ในรายงานนี้จึงอ้างจากผลวัดแทน **[Measured]**
