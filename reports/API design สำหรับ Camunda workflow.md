# ให้ business resource ถือสถานะ แล้วให้ Camunda ขับ orchestration

**คำตอบสั้น:** ออกแบบ API รอบ **business resource หนึ่งตัว** เช่น `/loan-applications/{id}` แทนการเปิด engine ออกไปตรงๆ แต่ละ step มี **endpoint และ DTO ของตัวเอง** เช่น `PUT /loan-applications/{id}/income` ส่วน confirm และ cancel ให้เป็น action resource แยก เช่น `POST /loan-applications/{id}/confirmation` ทุก response คืน representation เดียวกัน คือ `status` + `currentStep` + `steps[]` + **`allowedActions` ที่ server คำนวณให้** พร้อม `ETag` จาก `@Version` ของ aggregate ฝั่ง API ฝั่ง write บังคับ `If-Match` และใช้ `Idempotency-Key` กับ start และ confirm กฎข้อที่สำคัญที่สุดคือ **ห้าม client ถือ engine task ID** และ**ห้ามใช้ engine เป็นแหล่งเดียวของสถานะที่ API แสดง** เหตุผลคือใน Camunda 8 engine เป็น remote system ที่ไม่มี transaction ร่วมกับแอป และ read API ของมันเป็น eventually consistent ([Camunda: Deal with problems and exceptions](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/), [Camunda REST data fetching](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/orchestration-cluster-api-rest-data-fetching/)) รายงานนี้ครอบคลุมเฉพาะ **Camunda 8.10** ซึ่งใช้งานผ่าน `camunda-spring-boot-starter` ที่ bundle Spring Boot 4.1.x ([Camunda Spring Boot Starter](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/)) แหล่งอ้างอิงขัดกันในบางจุดที่สำคัญ เช่น invalid transition ควรเป็น 409 หรือ 400, ETag mismatch ควรเป็น 412 หรือ 409, และควรใช้ 422 หรือไม่ ดังนั้นทีมต้อง **เลือกตระกูล guideline หนึ่งตระกูลแล้วเขียนลงใน API contract** รายงานนี้ชี้ให้เห็นทุกจุดที่แหล่งขัดกัน

---

## วิธีอ่านรายงาน และเวอร์ชันที่ใช้อ้างอิง (ณ ธันวาคม 2026)

รายงานติดป้ายกำกับทุกข้อความเพื่อแยกน้ำหนักของหลักฐาน **[Official]** คือ spec, RFC หรือ guideline ที่เผยแพร่เป็นทางการ ได้แก่ Camunda docs, Spring docs, IETF RFC/draft, Zalando, Google AIP และ Microsoft Azure guidelines **[Vendor/Blog]** คือตัวอย่างจาก API จริง (Stripe, PayPal), blog ของ Camunda/Spring หรือ community repo และ forum ซึ่งเป็นหลักฐานว่ามีคนทำจริง แต่ไม่ใช่กฎ **[Inference]** คือข้อสรุปหรือข้อแนะนำของผู้เขียนที่ประกอบขึ้นจากแหล่งข้างต้น

| Component | สถานะ ณ ธ.ค. 2026 | แหล่ง |
|---|---|---|
| Camunda 8.10 | GA วันที่ 13 ต.ค. 2026, standard maintenance ถึง 11 เม.ย. 2028 ส่วน 8.11 ยัง "unreleased" | [8.10 announcements](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/8100-announcements/), [docs version selector](https://docs.camunda.io/docs/components/concepts/process-instance-creation/) |
| Camunda 8.10 breaking | ถอด Operate API และ Tasklist API (v1) ออกแล้ว ให้ใช้ Orchestration Cluster REST API **v2** แทน และถอด Zeebe Process Test ให้ใช้ Camunda Process Test แทน | [8.10 announcements](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/8100-announcements/) |
| `camunda-spring-boot-starter` 8.10.x | bundle **Spring Boot 4.1.x** และใช้กับ 4.2.x ได้, JDK 17+, ใช้ REST เป็น protocol default | [Starter getting started](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/) |
| Spring HATEOAS | 3.1.2 (2026-08-21) ต้องใช้ Jackson 3 | [Spring HATEOAS reference](https://docs.spring.io/spring-hateoas/docs/current/reference/html/), [Spring blog: Jackson 3](https://spring.io/blog/2025/10/07/introducing-jackson-3-support-in-spring/) |
| Spring Modulith | 2.2.0 | [Spring Modulith events](https://docs.spring.io/spring-modulith/reference/events.html) |
| springdoc-openapi | Boot 4 ต้องใช้ v3 (เอกสารอ้าง 3.3.0) | [springdoc.org](https://springdoc.org/) |
| Spring Statemachine | **no longer maintained** | [spring-statemachine README](https://github.com/spring-projects/spring-statemachine) |
| `Idempotency-Key` header | **ยังเป็น Internet-Draft** คือ draft-ietf-httpapi-idempotency-key-header-09 (21 พ.ย. 2026, หมดอายุ 25 พ.ค. 2027) ยังไม่เป็น RFC | [Datatracker](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/) |
| Problem Details | RFC 9457 (obsoletes RFC 7807) | [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html#appendix-D) |

---

## หนึ่ง business resource, หนึ่ง endpoint ต่อ step และไม่มี task ID หลุดออกไป

**ข้อแนะนำ:** ใช้ business resource เป็นศูนย์กลาง แต่ละ step เป็น sub-resource คำนามที่มี schema ของตัวเอง ส่วน confirm และ cancel เป็น action resource แยก ห้ามเปิด `POST /tasks/{taskId}/complete` แบบ generic ให้ client

### guideline แบ่งเป็นสองค่าย แต่เห็นตรงกันว่า business resource ต้องเป็นศูนย์กลาง

**[Official]** Google และ Azure อนุญาต custom method แบบ `POST /things/{id}:verb` Google ไปไกลกว่านั้นด้วยการกำหนดว่า state ต้องเปลี่ยนผ่าน transition method เท่านั้น "should not be updated through an update method" ([AIP-216](https://google.aip.dev/216)) และ path ของ resource-based custom method ต้องมี `name` เป็นตัวแปรเดียว ([AIP-136](https://google.aip.dev/136)) Azure กำหนดว่า action ต้องใช้ POST และชื่อต้องเป็นคำกริยา โดยห้ามใช้ action แทน CRUD ที่ใช้ได้อยู่แล้ว ([Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)) Zalando อยู่อีกฝั่ง **#141 MUST keep URLs verb-free** และให้คิด action เป็น "letter box" คำนาม ([Zalando #141](https://opensource.zalando.com/restful-api-guidelines/#141), [#138](https://opensource.zalando.com/restful-api-guidelines/#138)) พร้อม **#139 SHOULD model complete business processes** เพื่อตัด "implicit invisible dependencies" และไม่ให้ API กลายเป็น wrapper บางๆ ที่โยน business logic ไปให้ client ([Zalando #139](https://opensource.zalando.com/restful-api-guidelines/#139)) **[Vendor/Blog]** PayPal และ Stripe ใช้ verb sub-path ที่ไม่มี colon เช่น `POST /v2/checkout/orders/{id}/capture` ([PayPal Orders v2](https://developer.paypal.com/api/orders/v2/), [Stripe confirm](https://docs.stripe.com/api/payment_intents/confirm))

**[Inference]** ทั้งสองค่ายพาไปที่ข้อสรุปเดียวกัน คือ resource ต้องชื่อตามธุรกิจ ไม่ใช่ตาม engine anti-pattern ตัวจริงคือ **การผสมสไตล์** ภายในองค์กรเดียว รายงานนี้ใช้สไตล์ Zalando (คำนาม) เป็นค่า default ด้วยเหตุผลเชิงปฏิบัติ คือ `:` ใน path ต้องระวังเป็นพิเศษทั้งใน framework และ API gateway ([AIP-136](https://google.aip.dev/136) ระบุ syntax นี้, Azure เองก็ห้ามใช้ `:` ใน resource id เพื่อกันชน) ถ้าองค์กรใช้ Google AIP อยู่แล้ว ให้สลับเป็น `:confirm` ได้ทันที

### ตาราง endpoint ที่แนะนำ

| Method + path | ใช้ทำอะไร | Request headers | Success | หมายเหตุ |
|---|---|---|---|---|
| `POST /loan-applications` | start process | `Idempotency-Key` (required) | **201** + `Location` + `ETag` + body | ใช้ 202 + `Location` เฉพาะกรณีที่การสร้างเป็น async จริงๆ |
| `GET /loan-applications/{id}` | อ่านสถานะ + allowed actions | `If-None-Match` (optional) | 200 + `ETag` / 304 | resource นี้ทำหน้าที่ status monitor ไปด้วย |
| `PUT /loan-applications/{id}/personal-info` | submit/แก้ step 1 | `If-Match` (required) | 200 + `ETag` ใหม่ + `Application` representation | PUT เป็น idempotent อยู่แล้วต่อ version |
| `PUT /loan-applications/{id}/income` | submit/แก้ step 2 | `If-Match` | 200 | DTO แยกของ step นี้ |
| `PUT /loan-applications/{id}/documents` | submit step 3 | `If-Match` | 200 | |
| `GET /loan-applications/{id}/income` | อ่านข้อมูล step คืน | — | 200 | sub-resource อ่านคืนได้ (Zalando #143) |
| `POST /loan-applications/{id}/confirmation` | final confirm | `If-Match` + `Idempotency-Key` | **200** (sync) หรือ **202** (มี back-office งานยาวต่อ) | สไตล์ Google: `POST /loan-applications/{id}:confirm` |
| `POST /loan-applications/{id}/cancellation` | ยกเลิก/ถอน | `If-Match` + `Idempotency-Key` | 202 + `status: CANCELLING` | ส่งเป็น message ไปให้ BPMN จัดการ compensation (ดูหัวข้อ error) |
| `GET /loan-applications/{id}/history` | audit trail ฝั่งธุรกิจ | — | 200 | อ่านจากตาราง audit ใน app DB ไม่ใช่จาก engine |

**[Official]** ที่มาของรูปแบบนี้มีดังนี้ create ด้วย POST ควรคืน 201 + `Location` และ create แบบ async ควรคืน 202 ([Zalando #148](https://opensource.zalando.com/restful-api-guidelines/#148)) sub-resource ระบุด้วย path segment และใช้ nesting เฉพาะเมื่อ sub-resource อยู่นอก parent ไม่ได้ โดยลึกไม่เกิน 3 ชั้น ([Zalando #143](https://opensource.zalando.com/restful-api-guidelines/#143), [#145](https://opensource.zalando.com/restful-api-guidelines/#145), [#147](https://opensource.zalando.com/restful-api-guidelines/#147)) transition method ควรคืน "the resource itself" ([AIP-216](https://google.aip.dev/216))

### ทำไมต้องแยก endpoint ต่อ step แทน `POST /steps/{stepName}`

**[Official]** ใน OpenAPI 3.1.1 `discriminator` เป็นแค่ "hint" และ "MUST NOT change the validation outcome" ส่วน property ที่ใช้แยกประเภทต้องเป็น required ไม่อย่างนั้นพฤติกรรมจะ undefined ([OAS 3.1.1 Discriminator](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object)) Google ให้ custom method แต่ละตัวมี request message ของตัวเอง ([AIP-136](https://google.aip.dev/136)) **[Vendor/Blog]** springdoc 3.x เปิด polymorphic converter เป็น default และสร้าง `oneOf` ให้ แต่มีประวัติ issue เรื่อง `@JsonSubTypes` ได้ `allOf` แทน `oneOf` หรือได้ `oneOf`/`allOf` ซ้อนกันไม่รู้จบ ทั้งสอง issue ถูกปิดไปแล้วโดยไม่ได้แก้ในโค้ด (#3103 ปิดเมื่อ ต.ค. 2025 ติดป้าย invalid ส่วน #2655 ปิดเมื่อ ก.ย. 2024 ติดป้าย not reproducible ทั้งที่ยังมีคนรายงานว่าเจอใน 2.6.0) ([springdoc #3103](https://github.com/springdoc/springdoc-openapi/issues/3103), [#2655](https://github.com/springdoc/springdoc-openapi/issues/2655)) จึงควร spike ดู `/v3/api-docs` ที่ได้จริงก่อนใช้ **[Inference]** ถ้าทำ endpoint เดียวแบบ polymorphic, spec จะผูก "`{stepName}` ใน path" กับ "type ของ body" ไม่ได้ server ต้อง cross-check เอง, codegen ฝั่ง client จะไม่เสถียร และ HAL-FORMS อธิบาย union ไม่ได้ ดังนั้น **ใช้ endpoint ต่อ step เป็น default** และเลือก `oneOf` + discriminator เฉพาะเมื่อ step เป็น dynamic ที่ config ได้ตอน runtime จริงๆ

### เหตุผลที่ห้ามเปิด engine task ID ออกไป

**[Vendor/Blog]** task ID ของ Camunda ถูกสร้างตอน runtime เมื่อ token มาถึง task จึง derive จาก model ไม่ได้ ([Camunda forum](https://forum.camunda.io/t/getting-task-id-error-task-with-given-id-cant-be-found-task-is-null/29253)) และ community แนะนำให้หา task ฝั่ง server จาก process instance + task name ([Camunda forum](https://forum.camunda.io/t/rest-call-current-task-id/13573)) Bernd Rücker (Camunda) เตือนว่า internal ID ของ engine unique แค่ภายใน engine เดียว ([DEV: Drafting your Camunda Cloud architecture](https://dev.to/camunda/drafting-your-camunda-cloud-architecture-connecting-the-workflow-engine-with-your-world-5110)) **[Official]** Zalando ตั้งหลัก "abstraction from implementation aspects" ไว้ใน API First ([Zalando guidelines](https://opensource.zalando.com/restful-api-guidelines/)) **[Inference]** ผลที่ตามมาเมื่อเปิด task ID มีสี่ข้อ ข้อแรก ID เปลี่ยนทุกครั้งที่ token วนกลับเข้า task (rework/loop) ทำให้ client bookmark ไม่ได้ ข้อสอง refactor BPMN เช่น split หรือ merge task หรือเปลี่ยน user task เป็น message event จะกลายเป็น breaking change ของ API ข้อสาม payload กลายเป็น `variables` map ที่ไม่มี type ข้อสี่ authorization ต้องไปทำราย task แทนที่จะทำราย business step ทางที่ถูกคือให้ facade แปลง `(applicationId, step)` ไปเป็น task หรือ message ปัจจุบันเองฝั่ง server

**กฎตัดสินใจ:** ถ้า client ต้องรู้ชื่อ BPMN element หรือ task key เพื่อทำงานต่อได้ แปลว่า API รั่ว ให้ย้ายการ mapping ไปไว้หลัง facade

---

## Endpoint แบบ common สำหรับหลาย state: common ข้างใน ไม่ใช่ใน contract

**ข้อแนะนำ:** ทำได้ แต่ให้ความเป็น "common" อยู่**ข้างในโค้ด** ไม่ใช่ใน API contract contract ที่ client เห็นยังคงเป็น endpoint ต่อ step เพราะแต่ละ step มี payload type ของตัวเอง ส่วนข้างในให้ทุก endpoint วิ่งเข้า pipeline เดียวกัน คือ `SubmitStep(id, step, payload)` ที่มี registry ของ handler ต่อ step วิธีนี้ได้ทั้งความชัดของ contract และไม่ต้องเขียนโค้ดซ้ำ ข้อยกเว้นมีกรณีเดียว คือ step เป็น dynamic ที่ business ตั้งค่าได้เองตอน runtime

### คำว่า "common" มีสามระดับ

| ระดับ | รูปแบบ | ข้อสรุป |
|---|---|---|
| A. common route ใน resource เดียว | `PUT /loan-applications/{id}/steps/{step}` | ทำได้ แต่เสียความชัดของ type |
| B. common action endpoint (command style) | `POST /loan-applications/{id}/actions` พร้อม body `{ "action": "SUBMIT_INCOME", "data": {...} }` | พอใช้ได้กับ BFF ภายในที่ทีมเดียวดูแล |
| C. generic engine endpoint | `POST /tasks/{taskId}/complete` ที่รับ `variables` map | **ไม่แนะนำ** ไม่มี guideline ใดรองรับสำหรับ business API |

### หลักฐานจาก spec และ guideline

**[Official]** ถ้าใช้ endpoint เดียวรับหลาย payload ต้องใช้ `oneOf` คู่กับ `discriminator` แต่ OpenAPI 3.1.1 ระบุว่า discriminator "gives a hint" และ "MUST NOT change the validation outcome" ใช้ได้เฉพาะกับ `oneOf`/`anyOf`/`allOf` และค่าที่ใช้เลือก schema มาจาก property ใน payload เท่านั้น spec จึงไม่มีวิธีผูกค่า `{step}` ใน path เข้ากับ schema ของ body ([OAS 3.1.1 §4.8.25](https://spec.openapis.org/oas/v3.1.1.html#discriminator-object), [§4.8.25.3](https://spec.openapis.org/oas/v3.1.1.html#options-for-mapping-values-to-schemas)) Google กำหนดว่า resource-based custom method ต้องมี path variable ชื่อ `name` "and be the only variable in the URI path" ดังนั้น segment `{step}` ที่เปลี่ยนค่าได้จึงขัดกับ AIP และ custom method แต่ละตัว **ควร** (should) มี request message ของตัวเอง ([AIP-136](https://google.aip.dev/136)) Azure ยอมรับ polymorphism โดยกำหนด **DO** ให้มี discriminator field ([json-use-discriminator-for-polymorphism](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md#json-use-discriminator-for-polymorphism)) และ **SHOULD** ให้เป็น extensible enum ([json-polymorphism-kind-extensible](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md#json-polymorphism-kind-extensible)) ส่วนชื่อ `kind` เป็นแค่คำแนะนำจาก naming guideline ไม่ใช่กฎ Spring HATEOAS 3.1.2 สร้าง HAL-FORMS template จาก request body type ของ controller method เป็นรายการ `properties` แบบแบน และดึง `required`/`regex`/`min`/`max` มาจาก Bean Validation ([Spring HATEOAS reference §4.2](https://docs.spring.io/spring-hateoas/docs/current/reference/html/)) เอกสารไม่ได้พูดถึง request body แบบ polymorphic เลย **[Inference]** ดังนั้น template เดียวน่าจะอธิบาย payload ได้แค่แบบเดียว ข้อนี้ยังไม่ได้ยืนยันกับ HAL-FORMS spec ต้นฉบับเพราะเปิดหน้า spec ไม่ได้ (TLS error) **[Vendor/Blog]** springdoc มีประวัติ issue เรื่อง `@JsonSubTypes` + `oneOf` ซึ่งปิดไปแล้วโดยไม่ได้แก้ในโค้ด ([springdoc #3103](https://github.com/springdoc/springdoc-openapi/issues/3103), [#2655](https://github.com/springdoc/springdoc-openapi/issues/2655)) ดังนั้นต้อง spike ก่อนใช้

### ผลที่ตามมาถ้าทำ endpoint แบบ generic

| ผลกระทบ | A: `{step}` อยู่ใน path | B: action อยู่ใน body | หลักฐาน |
|---|---|---|---|
| Contract อ่อนลง | body เป็น `oneOf` และผูกกับ `{step}` ไม่ได้ | body เป็น `oneOf` | [Official] [OAS §4.8.25.3](https://spec.openapis.org/oas/v3.1.1.html#options-for-mapping-values-to-schemas) ส่วนผลต่อ codegen เป็น [Inference] |
| Server ต้อง cross-check เอง | ต้องเทียบ `{step}` กับ type ของ body ถ้าไม่ตรงตอบ 400/422 ถ้าไม่มี step นั้นตอบ 404 | dispatch ตาม `action` ใน body ถ้าไม่รู้จัก action ตอบ 400/422 | [Inference] |
| Gateway (Apigee) | **ยังทำได้** โดยใช้ `MatchesPath "/loan-applications/*/steps/income"` คู่กับ `request.verb` ให้ policy แยกต่อ step (`*` แทนหนึ่ง path element) | ต้องใช้ ExtractVariables ดึงค่าด้วย JSONPath ก่อน ซึ่งทำงานเฉพาะเมื่อ `Content-Type` เป็น `application/json` และต้องวางไว้ก่อน policy ที่อ่านค่านั้น | [Official] [Apigee conditions](https://docs.cloud.google.com/apigee/docs/api-platform/fundamentals/flow-variables-and-conditions), [ExtractVariables](https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/extract-variables-policy) |
| Observability | key `uri` คือ "URI pattern for the matching handler" ทุก step จึงรวมเป็น `/…/steps/{step}` series เดียว | ทุก action รวมอยู่ที่ `/…/actions` | [Official] [Spring Framework observability](https://docs.spring.io/spring-framework/reference/integration/observability.html) ส่วนเรื่องรวม series และต้องเพิ่ม tag เองเป็น [Inference] |
| Authorization ต่อ step (Spring Security) | **ยังทำได้ตาม URL** โดยใช้ `requestMatchers("/…/steps/{step}")` คู่กับ `access(...)` ที่อ่าน path variable หรือแยก matcher ต่อ step | "Spring Security only matches paths" ต้องย้ายไปเช็คใน use case หรือเขียน custom `RequestMatcher` | [Official] [Authorize HTTP requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html) |
| Breaking change ตรวจยากขึ้น | changelog ของ OpenAPI ชี้ไปที่ operation ที่ใช้ร่วมกัน บอกจาก path ไม่ได้ว่ากระทบ step ไหน | เหมือน A | [Inference] |
| เสี่ยงหลุดไปผูกกับ BPMN | ถ้า `{step}` คือ BPMN element id การ refactor process จะทำให้ API แตก | ถ้า `action` คือ BPMN element id ก็แตกเหมือนกัน | [Inference] |

**[Inference] ส่วนที่ควรเป็น common อยู่แล้วไม่ว่าจะเลือกแบบไหน:** representation ของ `GET /{id}` (`status`, `currentStep`, `steps[]`, `allowedActions[]`), `ETag`/`If-Match`, `Idempotency-Key`, `type` ของ problem+json, `/cancellation`, `/confirmation`, `/history` และ `WorkflowPort.signalStep(id, step)` ฝั่ง Camunda ที่ map step ไปเป็นชื่อ message ด้วย correlation key ตัวเดียวกัน สิ่งที่ต่างกันจริงระหว่าง step มีแค่ request DTO กับ validation เท่านั้น

### รูปแบบใน Spring Boot: contract ต่อ step แต่ใช้ pipeline เดียว (illustrative)

```java
// controller บาง: หนึ่ง method ต่อ step, DTO ชัด, OpenAPI/HAL-FORMS ได้ schema ตรง
@PutMapping("/{id}/income")
ApplicationView income(@PathVariable String id, @RequestHeader("If-Match") String ifMatch,
                       @Valid @RequestBody IncomeRequest body) {
  return submitStep.handle(id, ETags.version(ifMatch), Step.INCOME, body);
}

// common pipeline: idempotency → version check → transition → audit → outbox
sealed interface StepPayload permits PersonalInfoRequest, IncomeRequest, DocumentsRequest {}

interface StepHandler<P extends StepPayload> {
  Step step();
  void apply(LoanApplication app, P payload);   // business rule เฉพาะ step
}
// Spring inject List<StepHandler<?>> แล้วสร้าง Map<Step, StepHandler<?>> ตอน startup
```

**[Inference]** ถ้าจะเพิ่ม step ใหม่ งานที่ต้องทำมีแค่ DTO หนึ่งตัว handler หนึ่งตัว controller method สามบรรทัด และค่าใหม่ใน enum `Step` ส่วน idempotency, ETag, audit และ outbox ไม่ต้องแตะเลย

**ข้อยกเว้น:** ใช้ระดับ A เมื่อ **step ถูกกำหนดตอน runtime** เช่น form builder, product หลายแบบที่ business ตั้ง step เองโดยไม่ต้อง deploy หรือทีม platform ที่ทำ workflow ให้หลาย domain ใช้ร่วมกัน กรณีนี้ให้ใช้ `PUT /{id}/steps/{stepKey}` ที่รับ body เป็น `object` เปิด `GET /{id}/steps/{stepKey}/schema` ให้ client ดึง JSON Schema ของ step นั้น และ validate ด้วย JSON Schema ตอน runtime แทน Bean Validation ต้องยอมรับว่าจะไม่ได้ type ที่ชัดจาก codegen และถ้าเป็น platform ให้วาง business facade ต่อ domain ไว้ข้างหน้า ไม่ให้ client ภายนอกเรียก generic API ตรงๆ ถ้าต้องทำแบบ generic จริง **ระดับ A ดีกว่าระดับ B** เพราะ step ยังอยู่ใน URL gateway และ Spring Security จึงยังตั้งกฎต่อ step ได้โดยไม่ต้องอ่าน body

**กฎตัดสินใจ:** ถ้า step รู้ตั้งแต่ตอน design (ซึ่งเป็นกรณีส่วนใหญ่) ให้ใช้ endpoint ต่อ step คู่กับ pipeline กลาง ถ้า step เป็น dynamic ตอน runtime ให้ใช้ endpoint แบบ generic คู่กับ JSON Schema ที่ server เปิดให้ดึง และไม่ว่ากรณีไหน**ห้ามเปิด engine task ID**

---

## สถานะที่บอกว่าทำอะไรต่อได้: `allowedActions` ที่ server คำนวณ โดยมี HATEOAS เป็นตัวเลือก

**ข้อแนะนำ:** ใช้ `status` แบบ lifecycle หยาบ คู่กับ `currentStep` และ `steps[]` สำหรับความคืบหน้า และใส่ **`allowedActions` เป็น array ของ object `{action, method, href}`** ที่ server คำนวณจาก status รวมกับสิทธิ์ของผู้ใช้ ใช้ HAL-FORMS เฉพาะเมื่อ frontend ต้องการ render ฟอร์มจาก metadata จริงๆ

### ออกแบบ status enum ให้ขยายได้

**[Official]** Google ให้ตั้งชื่อ field ว่า `state` (คำว่า "Status" สงวนไว้ให้ HTTP/gRPC) ให้เป็น output-only ห้ามตั้งค่าผ่าน Create หรือ Update ให้ใช้ past participle (`-ED`) สำหรับสถานะที่จบแล้วและ present participle (`-ING`) สำหรับสถานะที่กำลังเกิด และทุก state ต้องมี use case รองรับ ([AIP-216](https://google.aip.dev/216)) Azure ให้ใช้ extensible enum เว้นแต่ "positive that the symbol set will NEVER change" ([Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)) Zalando ให้ใช้ UPPER_SNAKE_CASE และอธิบาย extensible enum ไว้ใน `examples` + description ซึ่งแทนที่ `x-extensible-enum` ตั้งแต่ตุลาคม 2025 ([Zalando #240](https://opensource.zalando.com/restful-api-guidelines/#240), [#112](https://opensource.zalando.com/restful-api-guidelines/#112)) **[Vendor/Blog]** Stripe ตั้งชื่อ status ตามสิ่งที่ต้องทำต่อ เช่น `requires_confirmation` และ `requires_action` ([Stripe PaymentIntent](https://docs.stripe.com/api/payment_intents/object)) PayPal อธิบายแต่ละค่า status ด้วย `oneOf` ที่มี description ราย value ([PayPal schema.json](https://developer.paypal.com/api/orders/v2/schema.json)) **[Inference]** ชื่อ field จะใช้ `status` หรือ `state` ก็ได้ตาม convention ขององค์กร แต่**ห้าม mirror BPMN activity ID มาเป็น status** และให้เก็บความคืบหน้าราย step ไว้ใน `steps[]` แทนการเพิ่มค่า enum ไปเรื่อยๆ

### เทียบสามทางเลือกในการบอก next actions

**[Official]** Zalando กำหนด **#162 MUST level 2** และ **#163 MAY level 3** โดยเขียนว่า "We do not generally recommend to implement REST Maturity Level 3. HATEOAS comes with additional API complexity without real value in our SOA context" แต่ยอมรับว่าฝั่ง frontend หรือ human-facing อาจได้ประโยชน์ ([Zalando #163](https://opensource.zalando.com/restful-api-guidelines/#163)) ถ้าจะใส่ link ต้อง embed ใน JSON (#164) และ **MUST NOT** ใช้ `Link` header ของ RFC 8288 คู่กับ JSON (#166) ([Zalando #164](https://opensource.zalando.com/restful-api-guidelines/#164), [#166](https://opensource.zalando.com/restful-api-guidelines/#166)) Link Object ของ OpenAPI เป็นแค่ design-time และ "does not guarantee the caller's ability to successfully invoke it" ([OAS 3.1.1 Link Object](https://spec.openapis.org/oas/v3.1.1.html#link-object)) Spring HATEOAS 3.1.2 รองรับ affordance และ HAL-FORMS `_templates` ที่ดึง `required`/`regex`/`min`/`max` มาจาก Bean Validation และแนะนำให้ inject service เพื่อ "conditionally add other links (e.g. `cancel`, `amend`) that are driven by state" ([Spring HATEOAS reference](https://docs.spring.io/spring-hateoas/docs/current/reference/html/)) **[Vendor/Blog]** PayPal คืน `links[]` ที่มี `rel`/`href`/`method` ([PayPal REST responses](https://developer.paypal.com/api/rest/responses/)) Stripe คืน object `next_action` ([Stripe PaymentIntent](https://docs.stripe.com/api/payment_intents/object)) **ไม่มี guideline ใดใน Google, Azure หรือ Zalando ที่ตั้งชื่อ field `allowedActions` ไว้** มันจึงเป็น convention ที่เราตั้งขึ้นเอง

| ทางเลือก | สอดคล้องกับ | ข้อดี | ข้อเสีย |
|---|---|---|---|
| Docs only (status + ตาราง transition ในเอกสาร) | Zalando #162/#163, Google, Azure | ถูกที่สุด | client ต้อง implement กฎซ้ำ ทำให้ drift ได้ |
| **`allowedActions[]` แบบ typed** (แนะนำ) | level 2 + OpenAPI ปกติ | server เป็น single source of truth, codegen ทำงานได้ | เป็น convention ที่ตั้งเอง ต้อง document ให้ชัด |
| HAL / HAL-FORMS (`_links`, `_templates`) | Zalando "MAY", Spring HATEOAS | self-describing และได้ form metadata ด้วย | เพิ่มความซับซ้อน, tooling ฝั่ง OpenAPI ยังไม่รองรับดี, อธิบาย `oneOf` ไม่ได้ |

### ตัวอย่าง response (illustrative)

```http
GET /loan-applications/LA-2026-000123
HTTP/1.1 200 OK
ETag: "LA-2026-000123-7"
Content-Type: application/json
```
```json
{
  "id": "LA-2026-000123",
  "status": "IN_PROGRESS",
  "currentStep": "INCOME",
  "steps": [
    { "name": "PERSONAL_INFO", "status": "COMPLETED", "completedAt": "2026-12-15T03:10:00Z" },
    { "name": "INCOME",        "status": "IN_PROGRESS" },
    { "name": "DOCUMENTS",     "status": "NOT_STARTED" }
  ],
  "allowedActions": [
    { "action": "SUBMIT_INCOME",       "method": "PUT",  "href": "/loan-applications/LA-2026-000123/income" },
    { "action": "AMEND_PERSONAL_INFO", "method": "PUT",  "href": "/loan-applications/LA-2026-000123/personal-info" },
    { "action": "CANCEL",              "method": "POST", "href": "/loan-applications/LA-2026-000123/cancellation" }
  ],
  "updatedAt": "2026-12-15T03:12:44Z"
}
```

หลังจาก submit ครบทุก step แล้ว status จะเปลี่ยนเป็น `AWAITING_CONFIRMATION` และ `allowedActions` จะเหลือแค่ `CONFIRM` กับ `CANCEL` ถ้าจะใช้แบบ HAL-FORMS ให้ส่ง action เดียวกันออกไปเป็น `_links.confirm` และ `_templates.default` ซึ่ง Spring HATEOAS สร้างจาก affordance ของ controller method ให้อัตโนมัติ ([Spring HATEOAS reference](https://docs.spring.io/spring-hateoas/docs/current/reference/html/))

**ข้อยกเว้น:** ถ้า client เป็น machine-to-machine (SOA) ให้ใช้แบบ docs only ตามที่ Zalando ให้เหตุผลไว้ ถ้าเป็น SPA หรือ mobile ที่ทีมเดียวดูแล ใช้ `allowedActions` ถ้ามี generic form renderer ใช้ HAL-FORMS **กฎตัดสินใจ:** ไม่ว่าจะประกาศ action ไว้อย่างไร **server ยังต้อง enforce transition ทุกครั้ง** และต้องคืน 409 เมื่อผิด เพราะ OAS เองก็ระบุว่า link "does not guarantee" ว่าเรียกแล้วจะสำเร็จ

---

## Validation, idempotency และ ETag: สามชั้นป้องกันที่ทำงานคนละหน้าที่

**ข้อแนะนำ:** validate payload ราย step ใน API layer **ก่อน** เรียก engine ใช้ **strong ETag จาก `@Version`** และบังคับ `If-Match` บนทุก write ใช้ **`Idempotency-Key` บน start และ confirm** และใช้ **business key ที่มี UNIQUE constraint** กัน instance ซ้ำแบบถาวร

### Flow ของ write request หนึ่งครั้ง (ทีละชั้น)

ชั้น HTTP: request เข้ามาพร้อม `If-Match: "LA-...-7"` และ `Idempotency-Key` ถ้าไม่มี `If-Match` บน endpoint ที่บังคับ ให้ตอบ **428** ([RFC 6585 §3](https://www.rfc-editor.org/rfc/rfc6585.html#section-3)) ถ้าไม่มี key บน endpoint ที่บังคับ ให้ตอบ **400** ([Idempotency-Key draft-09 §2.7](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html))

ชั้น idempotency: insert แถว key เป็น `IN_PROGRESS` ภายใต้ UNIQUE `(scope, key)` ถ้าชน และ fingerprint ตรงกันและงานเสร็จแล้ว ให้ replay response เดิม ถ้างานยังไม่เสร็จ ให้ตอบ **409** ถ้า fingerprint ต่างกัน ให้ตอบ **422** ([draft-09 §2.6–2.7](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html))

ชั้น validation: Bean Validation บน DTO ของ step นั้น ถ้าไม่ผ่านให้ตอบ 400 หรือ 422 พร้อม `errors[]` ที่มี JSON Pointer ([RFC 9457 §3](https://www.rfc-editor.org/rfc/rfc9457.html#section-3))

ชั้น aggregate: โหลด aggregate แล้วเทียบ version ถ้าไม่ตรงให้ตอบ **412** ([RFC 9110 §13.1.1](https://www.rfc-editor.org/rfc/rfc9110.html#name-if-match)) จากนั้นเช็ค transition table ถ้า action ไม่อนุญาตในสถานะนี้ให้ตอบ **409** ([RFC 9110 §15.5.10](https://www.rfc-editor.org/rfc/rfc9110.html#name-409-conflict)) แล้วจึง save โดยมี JPA `@Version` คอยดัก race ที่เกิดระหว่างตอนเช็คกับตอน commit

ชั้น engine: ส่ง command ไป Camunda ซึ่งทำได้ทั้งแบบ sync หรือผ่าน outbox (ดูหัวข้อถัดไป)

### Idempotency: draft ของ IETF กับแนวทางของ vendor

**[Official]** draft-09 กำหนดว่า key "MUST be unique and MUST NOT be reused with another request with a different request payload" แนะนำให้ใช้ UUID **ไม่กำหนดอายุ key** (SHOULD publish policy) และระบุว่า fingerprint เป็น optional แต่ "A resource that does not use fingerprints cannot detect a key reused with a different payload" ([draft-09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html)) Zalando **#230 MAY** ให้เก็บ key "temporarily, e.g. for 24 hours" พร้อม response และ request hash และเตือนว่า resource กับ key cache ต้องอัปเดตแบบ transactional ([Zalando #230](https://opensource.zalando.com/restful-api-guidelines/#230)) ส่วน **#231 SHOULD** ใช้ secondary key ที่ "stored permanently in the resource" พร้อม uniqueness constraint และ retry ที่ชน key นี้ให้ตอบ **409** ([Zalando #231](https://opensource.zalando.com/restful-api-guidelines/#231)) Google AIP-155 ระบุว่า `request_id` "must guarantee idempotency" แต่ไม่พูดถึงกรณี payload ต่างกัน ([AIP-155](https://google.aip.dev/155)) Azure ใช้ OASIS Repeatable Requests โดยให้ track อย่างน้อย 5 นาที ([Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)) **[Vendor/Blog]** Stripe v1 เก็บ key 24 ชั่วโมง replay ได้ทั้ง status และ body (รวม 500 ด้วย) แต่**ไม่เก็บผลของ request ที่ validation fail** เพื่อให้ client แก้แล้ว retry ด้วย key เดิมได้ ([Stripe idempotent requests](https://docs.stripe.com/api/idempotent_requests))

**[Official] ฝั่ง Camunda 8:** ตั้งแต่ 8.9 มี **business ID** และถ้าเปิด uniqueness control ไว้ การ start ซ้ำในขณะที่ root instance เดิมยัง active จะถูกปฏิเสธด้วย `ALREADY_EXISTS` / HTTP 409 แต่หลัง instance จบแล้วนำ ID มาใช้ใหม่ได้ ส่วนการส่ง create ซ้ำแบบธรรมดา "creates a new process instance" ([Process instance creation](https://docs.camunda.io/docs/components/concepts/process-instance-creation/)) **[Inference]** เพราะ uniqueness ครอบคลุมแค่ *active* instance ควรวาง idempotency เป็นสองชั้น ชั้นแรกคือ business key ถาวรที่มี UNIQUE ใน app DB ชั้นที่สองคือ `Idempotency-Key` TTL ประมาณ 24 ชม. สำหรับ replay 201 เดิม แล้วเปิด C8 business ID uniqueness ไว้เป็นชั้นที่สามบนฝั่ง engine ส่วน step submit ผ่าน `PUT` + `If-Match` เป็น idempotent ต่อ version อยู่แล้ว key จึงสำคัญจริงแค่กับ start และ confirm

### Optimistic locking: ETag จาก version หรือจาก hash

**[Official]** `If-Match` ต้องใช้ strong comparison ดังนั้น weak ETag (`W/`) จะไม่มีทาง match สำหรับ write เลย และ server "MUST NOT perform the requested method" เมื่อเงื่อนไขเป็นเท็จ แต่ RFC เปิดช่องให้ตอบ **2xx ได้ถ้ารู้ว่าการเปลี่ยนแปลงนั้นสำเร็จไปแล้ว** ([RFC 9110 §13.1.1](https://www.rfc-editor.org/rfc/rfc9110.html#name-if-match), [§13.2.2](https://www.rfc-editor.org/rfc/rfc9110.html#name-precedence-of-preconditions)) Zalando และ Google ยอมรับ ETag ที่มาจาก version number ([Zalando #182](https://opensource.zalando.com/restful-api-guidelines/#182), [AIP-154](https://google.aip.dev/154)) แต่ **Azure แนะนำให้ใช้ hash ของ representation แทน version number** เพราะ version number ทำให้ client retry conditional update ที่สำเร็จไปแล้วไม่ได้ ([Azure Guidelines](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md)) Spring Framework 7.1 ไม่มีกลไก `If-Match` อัตโนมัติสำหรับ write แต่บอกว่า "For conditional `POST`, `PUT`, and `DELETE`, you can instead set the response to 412" ([Spring MVC HTTP Caching](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-caching.html)) และ `ShallowEtagHeaderFilter` ระบุว่า `If-Match` "outside the scope of this filter" ([Spring MVC Filters](https://docs.spring.io/spring-framework/reference/web/webmvc/filters.html))

**[Inference]** แนะนำให้ใช้ **version-number ETag (`"<id>-<version>"`) คู่กับ Idempotency-Key** เพื่อปิดจุดอ่อนที่ Azure ชี้ไว้ version ต้องเป็นของ aggregate ใน app DB **ไม่ใช่ของ engine** เพราะ task ID หรือ state ของ engine เปลี่ยนจาก transition ภายในที่ client มองไม่เห็น และไม่เปลี่ยนเมื่อข้อมูล step ฝั่งแอปเปลี่ยน ทุก transition ที่ client มองเห็นได้ต้อง bump version รวมถึงกรณีที่ worker อัปเดตผลแบบ async ด้วย

### ตาราง status code (รวมจุดที่แหล่งขัดกัน)

| สถานการณ์ | แนะนำ | ทางเลือก / ความขัดแย้ง | อ้างอิง |
|---|---|---|---|
| Start สำเร็จแบบ sync | **201** + `Location` + `ETag` | — | [RFC 9110 §15.3.2](https://www.rfc-editor.org/rfc/rfc9110.html#name-201-created), [Zalando #148](https://opensource.zalando.com/restful-api-guidelines/#148) |
| Start หรือ confirm ที่ใช้เวลานาน | **202** + `Location`/status monitor + `Retry-After` | Azure: LRO เมื่อ p99 > 1 วินาที และ "SHOULD NOT return other 2xx", Google: LRO เมื่อเกิน ~10 วินาที | [Azure](https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md), [AIP-151](https://google.aip.dev/151), [Zalando #253](https://opensource.zalando.com/restful-api-guidelines/#253) |
| Submit step / confirm สำเร็จ | **200** + resource ที่อัปเดตแล้ว + `ETag` ใหม่ | — | [AIP-216](https://google.aip.dev/216) |
| Business key ซ้ำกับ instance ที่ active อยู่ | **409** + link ไป instance เดิม | C8 business ID uniqueness → 409 `ALREADY_EXISTS` | [Zalando #231](https://opensource.zalando.com/restful-api-guidelines/#231), [Camunda](https://docs.camunda.io/docs/components/concepts/process-instance-creation/) |
| Payload ผิด (field/schema) | **400** หรือ **422** (เลือกอย่างเดียวแล้ว document) | **ขัดกัน:** Zalando ระบุ 422 "do not use" ให้ใช้ 400 แทน, RFC 9110/9457 และ PayPal ใช้ 422 | [Zalando status codes](https://opensource.zalando.com/restful-api-guidelines/#http-status-codes-and-errors), [RFC 9457 §3](https://www.rfc-editor.org/rfc/rfc9457.html#section-3) |
| Action ไม่อนุญาตใน status ปัจจุบัน | **409** + `currentStatus` + `allowedActions` | **ขัดกัน:** Google AIP-216 ใช้ `FAILED_PRECONDITION` = **400**, PayPal ใช้ 409, Zalando "MUST be documented" | [RFC 9110 §15.5.10](https://www.rfc-editor.org/rfc/rfc9110.html#name-409-conflict), [AIP-216](https://google.aip.dev/216), [PayPal schema](https://developer.paypal.com/api/orders/v2/schema.json) |
| `If-Match` ไม่ตรง (stale) | **412** | **ขัดกัน:** Google AIP-154 ใช้ `ABORTED` = **409** (เปลี่ยนจาก FAILED_PRECONDITION เมื่อ 2021-03-05), Zalando ระบุชัดว่า "412 not 409" | [RFC 9110 §15.5.13](https://www.rfc-editor.org/rfc/rfc9110.html#name-412-precondition-failed), [AIP-154](https://google.aip.dev/154), [Zalando](https://opensource.zalando.com/restful-api-guidelines/#http-status-codes-and-errors) |
| ไม่มี `If-Match` บน write ที่บังคับ | **428** | Google: `INVALID_ARGUMENT` (400) | [RFC 6585](https://www.rfc-editor.org/rfc/rfc6585.html#section-3), [AIP-154](https://google.aip.dev/154) |
| ไม่มี `Idempotency-Key` บน endpoint ที่บังคับ | **400** | — | [draft-09 §2.7](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html) |
| Key เดิมแต่ payload ต่างกัน | **422** | ขัดกับกฎ "no 422" ของ Zalando ให้ document เป็นข้อยกเว้น | [draft-09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html) |
| Key เดิม request แรกยังทำงานอยู่ | **409** (retry ได้) | — | [draft-09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html) |
| Key เดิม request แรกเสร็จแล้ว | replay response เดิม | Stripe v2 คืนสถานะที่อัปเดตแล้วแทนการ replay | [Stripe](https://docs.stripe.com/api/idempotent_requests) |
| Submit step ขณะที่ step ก่อนหน้ายัง process แบบ async | **409** + `Retry-After` | **ห้ามใช้ 425**: RFC 8470 นิยาม 425 ไว้สำหรับ TLS early data เท่านั้น | [RFC 8470 §5.2](https://www.rfc-editor.org/rfc/rfc8470.html#section-5.2) |
| ไม่พบ หรือผู้เรียกไม่มีสิทธิ์เห็น | **404** | — | [RFC 9110 §15.5.5](https://www.rfc-editor.org/rfc/rfc9110.html#name-404-not-found) |
| อ่าน instance ที่จบแล้ว (CONFIRMED/CANCELLED/EXPIRED) | **200** พร้อม terminal status, write → 409 | 410 ใช้เฉพาะกรณีที่ purge ไปแล้ว ("not necessary") | [RFC 9110 §15.5.11](https://www.rfc-editor.org/rfc/rfc9110.html#name-410-gone), [Zalando](https://opensource.zalando.com/restful-api-guidelines/#http-status-codes-and-errors) |
| Engine ติดต่อไม่ได้ / timeout ที่ไม่รู้ผล | **503** + `Retry-After` / **504** (client retry ด้วย key เดิม) | [Inference] | — |

ตัวอย่าง 409 ในรูป `application/problem+json` (illustrative):

```json
{
  "type": "https://api.example.com/problems/action-not-allowed",
  "title": "Action not allowed in current status",
  "status": 409,
  "detail": "CONFIRM requires all steps completed; DOCUMENTS is NOT_STARTED.",
  "currentStatus": "IN_PROGRESS",
  "allowedActions": ["SUBMIT_INCOME", "CANCEL"]
}
```

**[Official]** RFC 9457 กำหนดว่า `status` เป็นแค่ "advisory" และต้องตรงกับ HTTP status จริง ถ้ามีหลายปัญหาต่างประเภทให้คืนปัญหาที่สำคัญที่สุด และห้ามเปิดรายละเอียด implementation ([RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html)) Zalando ระบุ **#176 MUST support problem JSON** และ **#177 MUST NOT expose stack traces** ([Zalando #176](https://opensource.zalando.com/restful-api-guidelines/#176))

**กฎตัดสินใจ:** ถ้าปัญหาเกิดเพราะ "ข้อมูลที่ client ถืออยู่เก่าไปแล้ว" ให้ตอบ 412 ถ้าเกิดเพราะ "สิ่งที่ขอขัดกับสถานะธุรกิจตอนนี้" ให้ตอบ 409 ถ้าเกิดเพราะ "ตัว payload เอง" ให้ตอบ 400 หรือ 422 ตามที่องค์กรเลือก

---

## Sync หรือ async ใน Camunda 8: ตอบจาก projection ของแอป ไม่ใช่จาก engine

**ข้อแนะนำ:** ให้ API ตอบจาก **projection ของตัวเองใน app DB** เสมอ ให้ engine เป็นตัวขับ orchestration และคอยส่งผลกลับมาอัปเดต projection เก็บข้อมูลแต่ละ step ไว้ในแอป และส่งให้ engine แค่ reference กับค่าที่ gateway ต้องใช้ ใช้ **message correlation ด้วย business key** แทนการไล่หา user task key เมื่อ step เป็นสิ่งที่ผู้ใช้ทำเองตามจังหวะของตัวเอง

### Flow ของ write request ใน Camunda 8 (remote engine, ทีละชั้น)

ชั้น API: `PUT /loan-applications/{id}/income` เข้ามาที่ controller

ชั้น engine command: controller เรียก `CamundaClient` ผ่าน REST v2 เพื่อ correlate message หรือ complete user task **[Official]** `POST /v2/messages/correlation` เป็น synchronous ถ้าสำเร็จจะคืน process instance key ถ้า correlate ไม่ได้ก็ไม่ correlate เลย และไม่มี buffering ส่วน `POST /v2/messages/publication` เป็น fire-and-forget แบบมี TTL buffer และใช้ message ID dedup ได้ ([Messages concept](https://docs.camunda.io/docs/components/concepts/messages/)) ด้าน `POST /v2/user-tasks/{key}/completion` ถูกระบุว่าเป็น "Strongly Consistent" ([Complete user task](https://docs.camunda.io/docs/apis-tools/camunda-api-rest/specifications/complete-user-task))

ชั้น engine ทำงานต่อ: broker รับ command แล้ว engine เดินต่อเองโดยอิสระ service task กลายเป็น job ที่ `@JobWorker` บน pod อื่นมาหยิบไปทำทีหลัง **[Official]** ระหว่าง worker กับ engine "no technical transaction spanning both components" ([Deal with problems](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/))

ชั้นกลับมาที่ client: **[Official]** endpoint สำหรับ read และ search ดึงข้อมูลจาก secondary storage ที่ "may lag behind the real-time state" GET ทันทีหลัง create อาจได้ 404 และ search อาจได้ผลว่าง ([REST data fetching](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/orchestration-cluster-api-rest-data-fetching/)) ใน 8.10 แม้แต่ Get resource ก็ย้ายไปเป็น eventually consistent แล้ว ([8.10 migration guide](https://docs.camunda.io/docs/apis-tools/migration-manuals/)) **[Inference]** ดังนั้น controller ควรตอบ 200 จาก projection ที่แอปรู้อยู่แล้ว **อย่า query Camunda เพื่อคำนวณ `allowedActions` ใน request เดียวกัน**

**[Vendor/Blog] ข้อขัดกัน:** blog ของ 8.8 เขียนว่า "Zeebe uses an exporterless architecture" ([Camunda blog 8.8](https://camunda.com/blog/2025/11/whats-different-orchestration-cluster-camunda-88/)) แต่ official docs ยังยืนว่า read เป็น eventually consistent ให้ยึด official docs เป็นหลัก

### `awaitCompletion` ไม่ใช่คำตอบสำหรับ wizard

**[Official]** create-with-result จะตอบก็ต่อเมื่อ "the process execution is complete" และออกแบบมาสำหรับ process สั้น ถ้า response หาย การส่งซ้ำ "creates a new process instance" ([Process instance creation](https://docs.camunda.io/docs/components/concepts/process-instance-creation/)) **[Inference]** process ที่รอผู้ใช้หลาย step ไม่มีวัน "complete" ภายในหนึ่ง request จึงใช้ `awaitCompletion` ไม่ได้ ใช้ได้เฉพาะ sub-process สั้นๆ หลัง confirm และต้องมี idempotency ครอบไว้ **[Vendor/Blog]** Rücker เสนอ pattern แบบ hybrid คือตอบ 200 เมื่อ happy path เร็ว และสลับเป็น 202 เมื่อใช้เวลานาน ([Rücker slides](https://www.slideshare.net/BerndRuecker/3-common-pitfalls-in-microservice-integration)) ผู้เขียนเห็นแค่ snippet ของ slide ไม่ได้อ่านทั้งชุด

### Model "step" ใน BPMN แบบไหน

**[Official]** Camunda Best Practices ระบุว่าถ้าผู้ใช้ทำเองตามจังหวะของตัวเอง "it is often the better choice not to model a user task" ให้ใช้ receive task หรือ message catch event ที่โค้ดของเรา correlate แทน และ event จากภายนอกควรเข้ามาที่ endpoint ของเราเองก่อนเรียก Camunda ([Routing events to processes](https://docs.camunda.io/docs/components/best-practices/development/routing-events-to-processes/)) ใช้ user task เมื่อ process *สั่ง* ให้คนทำงาน โดย assign ให้ candidate group, ส่งข้อมูลให้น้อยที่สุด และ "Other changes should go directly to the affected systems" ([Understanding human task management](https://docs.camunda.io/docs/components/best-practices/architecture/understanding-human-tasks-management/)) เก็บ process variable ให้น้อย ส่งแค่ reference ([Handling data in processes](https://docs.camunda.io/docs/components/best-practices/development/handling-data-in-processes/)) C8 มีเพดาน payload **4 MB ต่อ instance** แนะนำให้อยู่ที่ราว 1 MB และตัวเลขที่ไม่ใช่ integer จะเป็น IEEE-754 double ดังนั้นเงินควรเก็บเป็น string ([Variables](https://docs.camunda.io/docs/components/concepts/variables/)) message correlate กับ instance ที่รออยู่ได้ครั้งเดียวต่อ BPMN process ID และถ้ามีหลาย instance รอด้วย key เดียวกัน การเลือกจะ non-deterministic จึงต้องใช้ correlation key ที่ unique ([Messages](https://docs.camunda.io/docs/components/concepts/messages/))

**[Inference] กฎตัดสินใจสำหรับ "step":** ถ้า step เป็นแค่ข้อมูลที่ client กรอกและ engine ไม่ต้องตัดสินใจระหว่างทาง ให้ **แอปเก็บข้อมูลเอง และ signal engine ครั้งเดียวตอน confirm** ซึ่งเป็นแบบที่เรียบง่ายที่สุด submit step กลายเป็น CRUD แบบ sync ล้วนๆ ถ้า engine ต้องทำงานระหว่าง step เช่นเรียก external check, ตั้ง timer หมดอายุ หรือ route ตามข้อมูล ให้ใช้ **message catch event ต่อ step** ที่ correlate ด้วย business key ผ่าน *correlate* (ไม่ใช่ publish) เพื่อให้ API รู้ผลทันทีและตอบ 409 ได้ ถ้าขั้นนั้นต้องมีคนใน back-office claim งาน (เช่น approver) ให้ใช้ **Camunda user task** แล้วให้ worker หรือ listener เก็บ `userTaskKey` ไว้บน aggregate เพื่อเลี่ยงการ search แบบ eventually consistent Camunda ไม่มีหน้าเอกสารที่แนะนำแบบใดแบบหนึ่งให้กับ wizard แบบหลายหน้าโดยตรง กฎนี้ประกอบขึ้นจาก best practice หลายหน้า

### Camunda 8 ในมุมของ business API (สรุป)

| มิติ | Camunda 8.10 | แหล่ง |
| --- | --- | --- |
| ตำแหน่งของ engine | remote เป็น Orchestration Cluster เรียกผ่าน REST v2 (default) หรือ gRPC | [REST overview](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/orchestration-cluster-api-rest-overview/) |
| Transaction ร่วมกับ app DB | **ไม่ได้** ไม่มี joined transaction | [C8 best practice](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/) |
| response รู้ step ถัดไปทันทีหรือไม่ | ไม่รู้แน่นอน ต้องพึ่ง projection ของแอป หรือ polling | [Data fetching](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/orchestration-cluster-api-rest-data-fetching/) |
| ความสอดคล้องของ read | eventually consistent (มี 404 หรือผลว่างหลัง write) | [Data fetching](https://docs.camunda.io/docs/apis-tools/orchestration-cluster-api-rest/orchestration-cluster-api-rest-data-fetching/) |
| ปิด step | `POST /v2/user-tasks/{key}/completion` (รองรับเฉพาะ Camunda user task) | [Complete user task](https://docs.camunda.io/docs/apis-tools/camunda-api-rest/specifications/complete-user-task), [8.7 migration](https://docs.camunda.io/docs/8.7/apis-tools/migration-manuals/migrate-to-camunda-api) |
| Message | `correlation` (sync) หรือ `publication` (TTL + message ID dedup) | [C8 Messages](https://docs.camunda.io/docs/components/concepts/messages/) |
| Business key | business ID (8.9+) มี uniqueness แบบ opt-in → 409 และใช้เป็น correlation filter ได้ตั้งแต่ 8.10 | [Process instance creation](https://docs.camunda.io/docs/components/concepts/process-instance-creation/) |
| Worker | `@JobWorker` แบบ at-least-once ต้อง idempotent | [Writing good workers](https://docs.camunda.io/docs/components/best-practices/development/writing-good-workers/) |
| Error ถึง client | ส่วนใหญ่มาถึงแบบ async ในรูป retry, incident หรือ BPMN path | [C8 Incidents](https://docs.camunda.io/docs/components/concepts/incidents/) |
| Compensation | รองรับตั้งแต่ 8.5 | [C8 8.5 release notes](https://unsupported.docs.camunda.io/8.5/docs/reference/release-notes/850/) |
| History และ audit | secondary storage (ES/OS/RDBMS ตั้งแต่ 8.9) + user operations audit log (8.9) | [C8 Audit log](https://docs.camunda.io/docs/components/audit-log/overview/) |
| Spring Boot 4.1 | `camunda-spring-boot-starter` 8.10.x | [C8 starter](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/) |
| Testing | Camunda Process Test (`@CamundaSpringProcessTest`, Testcontainers) | [CPT getting started](https://docs.camunda.io/docs/apis-tools/testing/getting-started/) |
| สถานะซัพพอร์ต | 8.10 ถึง เม.ย. 2028 | [8.10 announcements](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/8100-announcements/) |

**[Official]** worker ต้อง idempotent ให้ตั้ง job timeout ตาม worst case ไม่ใช่ค่าเฉลี่ย และใช้ virtual threads (Java 21+) สำหรับงาน I/O ([Writing good workers](https://docs.camunda.io/docs/components/best-practices/development/writing-good-workers/))

---

## Error, compensation และ audit: ความล้มเหลวมาถึง client เป็นสถานะ ไม่ใช่ HTTP 5xx

**ข้อแนะนำ:** แยกช่องทาง error ออกเป็นสองช่อง ช่องแรกคือ **synchronous rejection** ในรูป 4xx problem+json ก่อนหรือตอนที่ engine ปฏิเสธ command ช่องที่สองคือ **asynchronous outcome** ที่สะท้อนออกมาเป็น `status` ของ resource ยกเลิกด้วย message ที่พาไปสู่ compensation ไม่ใช่ terminate instance และเก็บ **business audit ไว้ใน app DB** ไม่ใช่ใน engine history

### Technical reaction กับ business reaction

**[Official]** Camunda แยก reaction ไว้สองแบบ แบบ technical คือ retry ซึ่งเมื่อหมด retry จะเกิด **incident** ทำให้ instance ค้างที่ element นั้นจนกว่า operator จะแก้ แบบ business คือ BPMN error (`ThrowError`) ที่ model เป็น path ใน process และ Camunda บอกว่า "You don't want to model the retrying" ส่วน BPMN error ที่ไม่มีใครรับจะกลายเป็น incident ([Deal with problems](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)) fail job กำหนด retries และ backoff ได้ และ job timeout จะ reassign งานโดยไม่หัก retry ([Job workers](https://docs.camunda.io/docs/components/concepts/job-workers/)) เมื่อ resolve incident แล้ว engine "checks it again only when a worker next activates the job" ([C8 Incidents](https://docs.camunda.io/docs/components/concepts/incidents/)) **หน้า best practice ของ C8 ไม่ครอบคลุมการ map error สำหรับ synchronous request/response** ([same](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/))

**[Inference]** ให้ BPMN error ที่ถูกจับไว้ เช่น `CREDIT_CHECK_REJECTED` พา process ไปยัง status `REJECTED` พร้อม `reasonCode` และใช้ identifier เดียวกันเป็น suffix ของ problem `type` เมื่อ client พยายามทำ action ต่อแล้วได้ 409 ส่วนเมื่อมี incident เปิดอยู่ ให้แสดง status กลางๆ เช่น `NEEDS_ATTENTION` คู่กับ reference ID **ห้ามเปิดข้อความของ incident หรือ stack trace ออกไป** (สอดคล้องกับ RFC 9457 §5 และ Zalando #177) และให้ worker หรือ job ที่ทำงานเป็นรอบเขียน `INCIDENT_OPENED`/`RESOLVED` ลง app DB แทนการ query Operate ทุกครั้งที่มี GET

### Compensation: undo เฉพาะสิ่งที่ทำเสร็จไปแล้ว

**[Official]** หลักของ Camunda คือ "when you can't roll back tasks, you undo them" ผ่าน BPMN compensation event ([Deal with problems](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)) C8 รองรับตั้งแต่ **8.5** ([8.5 release notes](https://unsupported.docs.camunda.io/8.5/docs/reference/release-notes/850/)) handler จะรันเฉพาะ activity ที่ **completed** แล้ว ไม่รับประกันลำดับ และ "Compensation handlers of child processes are not invoked" ([Compensation events](https://docs.camunda.io/docs/components/modeler/bpmn/compensation-events/), [Compensation handler](https://docs.camunda.io/docs/components/modeler/bpmn/compensation-handler/)) **[Vendor/Blog]** Rücker อธิบาย saga ว่าเป็น business transaction ที่ยอมให้ไม่สอดคล้องกันชั่วคราว ([QCon slides](https://archive.qconlondon.com/system/files/presentation-slides/bernd_ruecker_-_lost_in_transaction_qcon_london.pdf), [trip-booking saga](https://github.com/plexiti/flowing-trip-booking-saga))

**[Inference]** ให้ `POST /cancellation` ไป correlate message `CancelRequested` ซึ่งเปิด interrupting event subprocess ที่มี compensation end event แล้วตอบ 202 พร้อม `CANCELLING` ใช้การ cancel process instance แบบดิบๆ เป็น admin operation เท่านั้น เพราะผู้เขียนอ่านเอกสารแล้วเข้าใจว่าการ terminate **ไม่ได้** รัน compensation ข้อนี้ยังไม่ได้ยืนยัน ถ้า confirm ถูกปฏิเสธ ให้ส่ง error boundary ไปยัง compensation throw เพื่อปลด hold หรือ reservation ที่ทำไว้ โดยให้แต่ละ undo step idempotent (เช่น `releaseHold(holdId)`) ดีที่สุดคือ **ให้ step ก่อน confirm เป็น draft ใน app DB ที่ไม่มี side effect ภายนอก** เพราะการ withdraw ก่อน confirm จะไม่ต้องมี compensation เลยและ saga จะเล็กลง และควรวาง step ที่ต้อง compensate ไว้ใน parent process หรือ embedded subprocess ไม่ใช่ใน call activity

### Audit: engine history เป็นแค่บันทึกเชิงปฏิบัติการ

**[Official]** Camunda 8.9 เพิ่ม user operations audit log ที่บันทึกว่าใคร (user, client หรือ AI agent) ทำอะไร แต่ "By default, only user operations are tracked, not client operations" และ retention ขึ้นกับ secondary storage ([C8 Audit log](https://docs.camunda.io/docs/components/audit-log/overview/)) 8.9 ยังทำให้ RDBMS เป็น secondary storage ระดับ first-class ด้วย ([What's new in 8.9](https://docs.camunda.io/docs/reference/announcements-release-notes/890/whats-new-in-89/))

**[Inference]** engine ไม่ได้บันทึกว่า "ใคร submit payload version ไหนให้ step 2" และ API ฝั่ง backend ก็เป็น *client* operation ซึ่ง C8 ไม่ track โดย default ให้สร้างตาราง append-only `workflow_event(workflow_id, process_instance_key, step, event_type, actor, occurred_at, payload_version, payload_hash, idempotency_key, trace_id)` แล้วเปิดเป็น `GET /{id}/history` ใช้ engine history เป็นแหล่งเสริมสำหรับคำถาม "ใคร resolve incident หรือ cancel instance"

**กฎตัดสินใจ:** ถ้าเป็นผลที่ *คาดไว้* (อนุมัติหรือปฏิเสธ) ให้ใช้ gateway คู่กับ status ถ้าเป็นข้อยกเว้นที่ทางธุรกิจมีทางรับมือ ให้ใช้ BPMN error คู่กับ status ถ้าเป็นความล้มเหลวทางเทคนิค ให้ใช้ retry หรือ incident และแสดง `NEEDS_ATTENTION` ห้ามแสดงผลลัพธ์ที่มาแบบ async เป็น HTTP 5xx ย้อนหลัง

---

## Spring Boot 4.1 / Java 21: aggregate ถือกฎ, outbox ส่งคำสั่ง, worker ส่งผลกลับ

**ข้อแนะนำ:** วางสี่ชั้น คือ controller, use case ต่อ action, aggregate (status + `@Version` + transition table) และ `WorkflowPort` ที่มี adapter สำหรับ Camunda ใช้ `ProblemDetail` สำหรับ error ใช้ **Spring Modulith event publication registry** เป็น outbox ไปยัง engine และใช้ `@JobWorker` เป็น inbound adapter ที่เรียก use case ชุดเดียวกับ controller **อย่าใช้ Spring Statemachine**

### หลักฐานของแต่ละส่วนประกอบ

**[Official]** Camunda มอง engine ว่าเป็น "a remote system for your applications, just like a database" ที่เชื่อมด้วย glue code และ job worker ([Connecting the workflow engine with your world](https://docs.camunda.io/docs/components/best-practices/development/connecting-the-workflow-engine-with-your-world/)) แต่**ไม่มีเอกสาร official ที่กำหนดโครงสร้างแบบ hexagonal** **[Vendor/Blog]** มี community repo หลายตัวที่ใช้ ports/adapters เพื่อแยก domain ออกจาก API ของ engine ([lwluc/camunda-ddd-and-clean-architecture](https://github.com/lwluc/camunda-ddd-and-clean-architecture), [bpm-crafters process-engine-api](https://bpm-crafters.github.io/process-engine-api-docs/stable/introduction/clean-architecture.html), [Miragon template](https://www.github.com/Miragon/miranum-connect-hexagonal-template)) **[Official]** Spring Statemachine "is no longer maintained" ([README](https://github.com/spring-projects/spring-statemachine)) Spring MVC รองรับ RFC 9457 ผ่าน `ProblemDetail`/`ErrorResponseException`/`ResponseEntityExceptionHandler` โดย `spring.mvc.problemdetails.enabled` ตั้ง handler ไว้ที่ order 0 ดังนั้น advice ของเราต้องอยู่ก่อนหน้า และตั้งแต่ 7.1 `instance` ไม่ถูกตั้งเป็น path อีกต่อไป ([Spring MVC Error Responses](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html)) ต้องจัดการทั้ง `MethodArgumentNotValidException` และ `HandlerMethodValidationException` และถ้าจะใช้ built-in method validation ต้องเอา `@Validated` ระดับ class ออก ([Spring MVC Validation](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-validation.html)) Spring Modulith 2.2.0 เขียน publication log "as part of the original business transaction" และ entry ที่ล้มเหลวจะค้างไว้ให้ retry หรือ resubmit ได้ ([Spring Modulith events](https://docs.spring.io/spring-modulith/reference/events.html)) Jackson 3 ย้าย package ไปที่ `tools.jackson` แต่ "jackson-annotations which remains unchanged" ([Spring blog: Jackson 3](https://spring.io/blog/2025/10/07/introducing-jackson-3-support-in-spring/)) `@JobWorker` มี `autoComplete=true` เป็น default และใช้ `CamundaError.bpmnError(...)` กับ `CamundaError.jobError(...)` สำหรับ error ([Starter configuration](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/configuration/))

**[Official] ข้อขัดกัน:** หน้า getting started ของ starter บอกว่า Spring Zeebe SDK "will be removed in 8.10" แต่หน้า announcements ของ 8.10 ไม่ได้ระบุการถอดนี้ไว้ ([Starter](https://docs.camunda.io/docs/apis-tools/camunda-spring-boot-starter/getting-started/) vs [8.10 announcements](https://docs.camunda.io/docs/reference/announcements-release-notes/8100/8100-announcements/)) ทางที่ปลอดภัยคือย้ายไปใช้ `CamundaClient` เลย

### โครง package (illustrative)

```
com.example.loan/
  api/                    LoanApplicationController, dto/(PersonalInfoRequest, IncomeRequest, ...),
                          ApplicationView, ApiErrors (@RestControllerAdvice, ProblemDetail)
  usecase/                StartApplication, SubmitStep, ConfirmApplication, CancelApplication  (@Transactional)
  domain/                 LoanApplication (@Version), Status, Action, Transitions, domain events  (no Spring/Camunda)
  port/                   WorkflowPort, LoanApplicationRepository, AuditLog
  adapter/camunda/        Camunda8WorkflowAdapter (CamundaClient), *JobWorker (inbound → use cases)
  adapter/persistence/    JPA entities / repositories, workflow_event, idempotency_record
  adapter/web/            IdempotencyFilter (UNIQUE(scope,key) + fingerprint)
```

### โค้ดย่อ (illustrative ไม่ได้ compile จริง)

```java
// domain: transition table คือที่มาของทั้ง guard และ allowedActions
enum Status { IN_PROGRESS, AWAITING_CONFIRMATION, CONFIRMING, CONFIRMED, REJECTED, CANCELLING, CANCELLED, NEEDS_ATTENTION }
enum Action { SUBMIT_PERSONAL_INFO, SUBMIT_INCOME, SUBMIT_DOCUMENTS, CONFIRM, CANCEL }

Set<Action> allowedActions() { return Transitions.allowed(status, completedSteps); } // + role guards
void apply(Action a) { status = Transitions.next(status, a); }  // ไม่อนุญาต → IllegalTransitionException → 409
```

```java
// use case: เช็ค version → transition → audit → event ทั้งหมดอยู่ใน local tx เดียว
@Transactional
public LoanApplication submitIncome(String id, long expectedVersion, IncomeRequest body) {
  var app = repo.findById(id).orElseThrow(NotFound::new);
  if (app.version() != expectedVersion) throw new PreconditionFailed(app);   // → 412
  app.submitIncome(body);                                                     // → 409 ถ้าผิด status
  audit.append(app, "STEP_SUBMITTED", body);
  events.publishEvent(new StepSubmitted(app.id(), "INCOME", app.version()));  // Modulith registry
  return app;                                                                 // @Version bump ตอน flush
}

// outbound adapter: รันหลัง commit แบบ at-least-once จึงต้องใช้ message ID ที่ deterministic
@ApplicationModuleListener
void on(StepSubmitted e) { workflow.signalStep(e.id(), e.step(), e.id() + ":" + e.step() + ":" + e.version()); }
```

**[Inference] ข้อแลกเปลี่ยนเรื่องลำดับ:** แบบที่แสดงข้างบนคือ "save ก่อน แล้วค่อยส่ง engine ผ่าน outbox" ข้อดีคือ DB เป็น source of truth และ engine ตามมาทีหลัง ข้อเสียคือ API จะรู้ไม่ได้ว่า engine ปฏิเสธหรือไม่ อีกแบบคือ "correlate แบบ sync ก่อน แล้วค่อย save" ซึ่งตอบ error ของ engine ได้ทันที แต่ถ้า DB commit ล้มเหลวหลังจากนั้น engine จะนำหน้าแอปไปแล้ว ต้องมี reconciliation มาช่วย **ห้ามเรียก `CamundaClient` ภายใน `@Transactional` แล้วคิดว่า rollback จะย้อนคำสั่งไปที่ engine ได้** ฝั่ง `@JobWorker` ที่ส่งผลกลับมาต้อง idempotent เช่น "อยู่ใน target status แล้วก็ no-op" เพราะ job ถูก activate แบบ at-least-once **[Vendor/Blog]** ไม่มีหน้า official ของ Camunda ที่แนะนำ outbox หน้า C8 พูดแค่ว่า "no joined transaction" + idempotency ([Deal with problems](https://docs.camunda.io/docs/components/best-practices/development/dealing-with-problems-and-exceptions/)) ส่วน pattern outbox มาจาก [microservices.io](https://microservices.io/patterns/data/transactional-outbox.html) และ Spring Modulith docs ยอมรับเองว่า native externalization "lacks critical features" ของ outbox เต็มรูปแบบ ([Spring Modulith events](https://docs.spring.io/spring-modulith/reference/events.html))

**[Inference] Testing:** ใช้ unit test สำหรับ transition table, `@WebMvcTest` สำหรับ ProblemDetail/ETag/428/412, `@DataJpaTest` + Testcontainers สำหรับ `@Version` และ `@CamundaSpringProcessTest` สำหรับ BPMN + worker + adapter ([Camunda Process Test](https://docs.camunda.io/docs/apis-tools/testing/getting-started/)) และเขียน scenario ที่ assert ทั้ง status ของ aggregate และตำแหน่งใน BPMN ไปพร้อมกัน เพื่อจับ drift ระหว่าง transition table กับ BPMN

**กฎตัดสินใจ:** ถ้าเป็นกฎว่า *client กดอะไรได้ตอนนี้* ให้อยู่ใน aggregate ถ้าเป็นกฎว่า *อะไรจะเกิดต่อไปตามเวลาหรือตามระบบอื่น* (timer, parallel, retry, compensation) ให้อยู่ใน BPMN และให้สองฝั่งสื่อสารกันผ่าน outbox (แอปไป engine) กับ worker (engine กลับมาที่แอป) เท่านั้น

---

## Conclusion

เรื่องที่ชัดขึ้นจากการรวบรวมหลักฐานคือ **ปัญหาหลักไม่ใช่ REST style แต่เป็นเรื่องใครเป็นเจ้าของสถานะ** guideline ทุกตระกูลชี้มาที่ business resource เหมือนกัน และ Camunda 8 บังคับให้แยก "สถานะที่ client เห็น" ออกจาก "สถานะของ orchestration" อยู่แล้ว เพราะ read API ของมันเป็น eventually consistent และไม่มี transaction ร่วมกับแอป เมื่อยอมรับข้อนี้ได้ ส่วนที่เหลือจะตามมาเอง `@Version` กลายเป็นทั้ง ETag และ optimistic lock, transition table กลายเป็นทั้ง guard (409) และ `allowedActions`, และ outbox กับ worker กลายเป็นสองทิศทางเพียงทางเดียวที่แอปคุยกับ engine ข้อแลกเปลี่ยนที่ต้องยอมรับคือกฎบางส่วนจะซ้ำกันระหว่าง aggregate กับ BPMN ซึ่งต้องคุมด้วย process test ไม่ใช่ด้วยการโยนทุกอย่างไปให้ engine

ในทางปฏิบัติ งานที่ต้องทำก่อนเขียนโค้ดคือ **ตัดสินใจเรื่อง status code ที่แหล่งขัดกันให้จบ แล้วเขียนลง contract** (409 หรือ 400, 412 หรือ 409, 400 หรือ 422) และ **ออกแบบให้ step ก่อน confirm เป็น draft ที่ไม่มี side effect** เพราะสองเรื่องนี้กำหนดว่า client จะซับซ้อนแค่ไหนและ saga จะใหญ่แค่ไหน

---

## Open questions / gaps

**เรื่องเวอร์ชันและ compatibility:** เอกสารของ Camunda ยังขัดกันเองว่าถอด Spring Zeebe SDK ออกใน 8.10 แล้วหรือยัง ยังไม่ได้ตรวจว่า Boot 4.1 จัดการเวอร์ชัน Spring HATEOAS และ Spring Modulith ตัวไหน ยังไม่ได้ตรวจว่ามี artifact `camunda-process-test-spring-boot-4` แยกหรือไม่ และยังไม่ได้ตรวจว่า community idempotency starter ใช้กับ Boot 4 / Jackson 3 ได้หรือไม่ (ถือว่ายังไม่ผ่านการตรวจสอบ)

**เรื่อง Camunda API:** method builder ของ `CamundaClient` 8.10 สำหรับ create, correlate และ publish (เช่น `newCorrelateMessageCommand`) ยังอ้างจาก Javadoc ยุค Zeebe มีเพียงชื่อ method ของ user task ที่เปลี่ยนแล้วที่ยืนยันได้ ยังไม่ได้ตรวจ error body ของ `/v2/messages/correlation` เมื่อไม่มีอะไร match, TTL default ของ publish, timeout ฝั่ง server ของ `awaitCompletion` และตัวเลข lag ของ exporter ยังไม่ได้ตรวจว่า uniqueness ของ business ID เป็น atomic เมื่อ create พร้อมกันข้าม partition หรือไม่ และหน้าเอกสารไม่ได้ระบุชัดว่าการ cancel process instance ข้าม compensation handler ส่วนที่รายงานนี้แนะนำให้ "cancel ผ่าน message" เป็น inference ที่ต้องทดลองยืนยัน

**เรื่องแนวทางที่ไม่มีแหล่ง official รองรับ:** Camunda ไม่มีหน้าใดแนะนำโดยตรงว่าจะ model wizard หลายหน้าอย่างไร (user task, message หรือให้แอปถือข้อมูล) ไม่ได้บอกว่า business API ควรแสดง incident หรือ BPMN error ให้ client อย่างไร ไม่ได้กำหนด pattern "202 + polling" และไม่ได้แนะนำ outbox หรือ ports/adapters ทั้งหมดนี้เป็นข้อสรุปของผู้เขียน ส่วน Google, Azure และ Zalando ไม่มีฝั่งใดตั้งชื่อ field `allowedActions` ไว้ และไม่มี status code มาตรฐานสำหรับ "step ก่อนหน้ายัง process แบบ async อยู่" (409 เป็นแค่ตัวที่ใกล้ที่สุด)

**เรื่อง Spring ที่ยังต้อง spike:** ชื่อ exception ที่แน่นอนเมื่อ version ชนกันใน Spring Data 4.x (คาดว่าเป็น `ObjectOptimisticLockingFailureException`) ชื่อ property `spring.mvc.problemdetails.enabled` ใน Boot 4 พฤติกรรมของ springdoc 3.x เมื่อใช้ Jackson 3 + `@JsonSubTypes` + discriminator การใช้ Bean Validation groups กับ `@RequestBody` ใน Spring 7 และ Spring HATEOAS 3.x มี `addIf`/`Links.andIf` หรือไม่ ยังไม่ได้วัดว่า OpenAPI generator แต่ละตัวรองรับ `oneOf` ได้ดีแค่ไหน ส่วนหัวข้อ common endpoint ยังมีสามเรื่องที่ไม่ได้ยืนยัน: HAL-FORMS spec ต้นฉบับเปิดไม่ได้ (TLS error) จึงยังไม่ได้ยืนยันว่า spec ไม่มี construct สำหรับ union, ใน Apigee ยังไม่ได้ตรวจลำดับการ match เมื่อ flow `/steps/*` กับ `/steps/income` ทับกัน, และ metric ของ Spring MVC ยังไม่ได้ทดลองว่าการเพิ่ม tag `step` ทำผ่าน `ObservationConvention` ได้ตามที่คาดไว้

**เรื่องมาตรฐานที่ยังเปลี่ยนได้:** `Idempotency-Key` ยังเป็น draft-09 ที่ยังไม่ผ่าน IESG review และยังไม่มี AD หรือ shepherd ดังนั้น status code (400/422/409) อาจเปลี่ยนก่อนเป็น RFC ยังไม่ได้ยืนยันว่า Stripe ใช้ status code อะไรเมื่อ "parameters differ" และยังไม่ได้ดู Microsoft Graph guidelines (bound actions) กับ HAL-FORMS spec ฉบับต้นทาง
