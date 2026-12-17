# Validation: debit-card-application.openapi.yaml (v0.2.0)

ตรวจเมื่อ 17 ธันวาคม 2026 · ไฟล์ที่ตรวจ: `specs/debit-card-application.openapi.yaml`

## สรุป

**ด้าน HTTP และ API ใช้อ้างอิงได้แล้ว:** หลังแก้ 9 จุด spec ผ่านโครงสร้าง OpenAPI 3.1 และ example ทุกตัวตรง schema ของตัวเอง (JSON Schema 2020-12) ผ่านกติกาที่ตรวจด้วย script จาก RFC 9110, RFC 9457, RFC 6585, RFC 6750 และ Idempotency-Key draft-09 รวม 107 check

**ด้านกฎหมายไทยยังอ้างอิงไม่ได้:** ตัวบท PDPA, กฎกระทรวง CDD ของ ปปง., ประกาศ market conduct ของ ธปท. และรูปแบบข้อมูลของ DOPA เปิดจากแหล่งทางการไม่ได้ในรอบนี้ จึงเขียนเป็นข้อที่ต้องให้ compliance ยืนยันใน spec (`info.description` หัวข้อ "Regulatory points not verified against official text") ไม่ได้อ้างว่าตรงกฎหมาย

## วิธีตรวจ

| ชั้น | เครื่องมือ | ผล |
|---|---|---|
| โครงสร้าง OpenAPI 3.1 | `openapi-spec-validator` | valid |
| Example ทุกตัว (request, response, problem) | `jsonschema` Draft 2020-12 พร้อม format checker | ตรง schema ทุกตัว |
| Negative payload 5 แบบ (field ของ action อื่น, `accepted: false`, เลขบัตรสั้น, action ไม่รู้จัก, risk check ที่มี data) | `jsonschema` | ถูก reject ทุกแบบ |
| กติกาจาก standard (ตารางถัดไป) | `validate_spec.py` | STANDARDS OK |
| เลขบัตรประชาชนตัวอย่าง | คำนวณ check digit mod 11 | ถูกต้อง |

รันซ้ำได้ด้วย:

```bash
pip install pyyaml openapi-spec-validator jsonschema
python3 specs/validate_spec.py specs/debit-card-application.openapi.yaml
```

## สิ่งที่แก้ให้ตรง standard

| # | ก่อนแก้ | หลังแก้ | อ้างอิง |
|---|---|---|---|
| 1 | 401 ไม่มี `WWW-Authenticate` | 401 ทุกตัวส่ง `WWW-Authenticate: Bearer realm="debit-card"` (มี `error="invalid_token"` เมื่อ token ใช้ไม่ได้) | RFC 9110 §15.5.2 "MUST send a WWW-Authenticate header field", RFC 6750 §3 |
| 2 | `Idempotency-Key` เป็นค่าไม่มี quote | เป็น Structured Field String ต้องมี double quote: `"0b6b2f6e-…"` | draft-ietf-httpapi-idempotency-key-header-09 §2.1 ("Its value MUST be a String"), RFC 9651 |
| 3 | ไม่ได้ระบุ status ตอนไม่ส่ง key | เพิ่ม 400 `idempotency-key-missing` ที่บอกวิธีแก้ใน `detail` | draft-09 §2.7 |
| 4 | ไม่มีกรณี request ที่ใช้ key เดียวกันยังทำงานไม่เสร็จ | เพิ่ม 409 `idempotency-request-in-progress` ทั้งตอนสร้างใบสมัครและใน `/actions` | draft-09 §2.6 (SHOULD) |
| 5 | ไม่ได้บอกวิธีคิด fingerprint | ระบุว่าใช้ SHA-256 ของ body ทั้งก้อน (`action` และ `data`) โดยเรียง key ก่อน ตามที่ draft ให้ resource ระบุไว้ใน documentation | draft-09 §2.4, §2.5.2 |
| 6 | `If-Match` ใช้ pattern ที่รับแค่ tag เดียว และ `W/"3"` จะได้ 400 | รับได้ทั้ง `*` และรายการ tag ตาม ABNF ส่วน weak tag ไม่ตรงด้วย strong comparison จึงได้ 412 | RFC 9110 §13.1.1 ("MUST use the strong comparison function") |
| 7 | 428 ไม่บอกวิธีส่งใหม่ | `detail` บอกให้อ่าน application แล้วส่ง `If-Match` | RFC 6585 §3 ("SHOULD explain how to resubmit") |
| 8 | `Idempotent-Replayed` เขียนเหมือนเป็น standard | ระบุว่าเป็น vendor convention (เช่น Stripe) draft ไม่ได้นิยามไว้ | draft-09 (ไม่มี header นี้) |
| 9 | Problem `status` เป็น integer ใดๆ, `const` ไม่มี `type` | `status` อยู่ระหว่าง 400–599 และต้องเท่ากับ HTTP status, `const: true` มี `type: boolean` เพื่อให้ code generator อ่านได้ | RFC 9457 §3.1.2 ("MUST use the same status code"), OpenAPI 3.1 |

## สิ่งที่ตรวจแล้วตรง standard อยู่แล้ว

- **ETag และ 412:** response ทุกตัวที่เปลี่ยน state ส่ง `ETag` แบบ strong และ 412 ส่ง `ETag` ปัจจุบันกลับไป ([RFC 9110 §8.8.3](https://www.rfc-editor.org/rfc/rfc9110.html#section-8.8.3), §13.1.1)
- **ลำดับการเช็ค:** เช็ค precondition เฉพาะเมื่อ request จะสำเร็จได้จริง ส่วน 400, 403 และ 404 มาก่อน 412 ([RFC 9110 §13.2.1](https://www.rfc-editor.org/rfc/rfc9110.html#section-13.2.1))
- **201 Created:** ส่ง `Location` และ `ETag` ของ resource ใหม่ ([RFC 9110 §15.3.2](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.3.2))
- **503:** ส่ง `Retry-After` แบบ delay-seconds ([RFC 9110 §10.2.3](https://www.rfc-editor.org/rfc/rfc9110.html#section-10.2.3))
- **Problem details:**
  - `type` เป็น absolute URI ตามที่ RFC แนะนำ
  - extension member (`errors`, `currentStatus`, `allowedActions`) ตั้งชื่อตาม §4 และ client ต้องข้าม member ที่ไม่รู้จักได้ (§3.2)
  - `errors[].pointer` ใช้ JSON Pointer แบบเดียวกับตัวอย่างใน §3 ([RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html), [RFC 6901](https://www.rfc-editor.org/rfc/rfc6901.html))
- **422 เมื่อใช้ key ซ้ำกับ body อื่น** และอายุ key 24 ชั่วโมงที่ประกาศไว้ใน spec ([draft-09](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/) §2.3, §2.7)
- **OpenAPI 3.1:**
  - discriminator `action` เป็น required ในทุก member ของ `oneOf` และ mapping ครบตรงกับ `ActionName`
  - ใช้ `examples` แทน `example` ที่ deprecated ใน Schema Object
  - `If-Match` และ `Idempotency-Key` ไม่อยู่ในชื่อ header ที่ OpenAPI สั่งให้ข้าม ([OpenAPI 3.1.1](https://spec.openapis.org/oas/v3.1.1.html))

## ข้อจำกัดที่ต้องรู้ก่อนอ้างอิง

- **Idempotency-Key ยังเป็น Internet-Draft** (draft-09, 21 พ.ย. 2026, หมดอายุ 25 พ.ค. 2027) ยังไม่ใช่ RFC รายละเอียดอาจเปลี่ยนได้ ถ้าจะทำให้ client เดิมที่ส่ง key แบบไม่มี quote ใช้ได้ด้วย server อาจรับทั้งสองแบบ แต่ spec ประกาศตาม draft
- **ไม่ได้ใช้ linter ภายนอก** อย่าง Spectral หรือ Redocly เพราะต้องดาวน์โหลด package มารัน ถ้าทีมใช้อยู่แล้วให้รันเพิ่มได้
- **ตัวอย่างใช้โดเมน `api.example.com`:** RFC 9457 §4 บอกว่า type URI SHOULD เปิดได้เป็นหน้าเอกสาร ก่อนใช้จริงต้องเปลี่ยนเป็นโดเมนจริงที่มีหน้าอธิบายแต่ละ problem
- **ไม่ได้ทดสอบกับ server จริง** ตรวจแค่ตัวเอกสาร spec reference implementation ใน `research_notes/` ใช้ pattern เดียวกัน แต่ยังไม่ได้ทำ endpoint บัตรเดบิตตัวนี้ และ reference ส่ง 412 (ไม่ใช่ 409) ให้ request ที่ใช้ key เดียวกันแล้วยิงพร้อมกัน ถ้าจะให้ตรง spec ต้องเพิ่มสถานะ "in progress" ตามที่ report Option B ระบุ

## ข้อที่ต้องให้ compliance ยืนยัน (ยังไม่ได้ตรวจกับตัวบท)

| เรื่อง | สิ่งที่ spec สมมติไว้ | ประเด็นที่ต้องยืนยัน | สถานะแหล่งข้อมูล |
|---|---|---|---|
| PDPA | step 3 เก็บ consent ราย purpose โดย `CARD_ISSUANCE` ต้อง granted | การประมวลผลเพื่อออกบัตรอาจใช้ฐานสัญญาแทน consent ถ้าใช่ step 3 ควรเป็นการรับทราบ privacy notice บวก consent เฉพาะเรื่องที่เลือกได้ | ราชกิจจานุเบกษาตอบ 403/Cloudflare, pdpc.or.th ตอบ 522, krisdika.go.th ใช้ cert ที่เครื่องมือไม่เชื่อถือ |
| AML/CDD | risk `HIGH` → `REJECTED` | ลูกค้าความเสี่ยงสูงต้องปฏิเสธ หรือต้องตรวจสอบแบบเข้มข้นแล้วให้ผู้บริหารอนุมัติ (ถ้าใช่ ต้องเพิ่ม status `REFERRED`) | amlo.go.th timeout, ราชกิจจานุเบกษา 403, FATF 403 |
| Market conduct ธปท. | ส่ง `disclosureId` และ `disclosureVersion` ที่ลูกค้ายอมรับ | ต้องแสดงเอกสารฉบับไหน และต้องเก็บหลักฐานอะไร | หน้า market conduct ของ ธปท. อ่านได้ แต่ไม่เจอเลขประกาศและเนื้อหาเรื่องเอกสารสรุปข้อมูล |
| DOPA | เลขบัตร, laser code (2 ตัวอักษร + 10 ตัวเลข), ชื่อ-นามสกุลไทย, วันเกิดแบบ ค.ศ. | รูปแบบ laser code และวันเกิดที่ต้องเป็น พ.ศ. หรือไม่ | หน้าตรวจสอบของ DOPA ปฏิเสธ request ได้แค่ข่าวที่อ้างคำชี้แจงของสำนักบริหารการทะเบียน ซึ่งยืนยันรายการ field และบอกว่าผลมีแค่ "ปกติ" หรือ "ไม่ปกติ" |

## แหล่งที่อ่านได้จริงในรอบนี้

- RFC 9110 (อ่านจากไฟล์ text ฉบับเต็ม) — §8.8.3, §10.2.3, §13.1.1, §13.2.1, §15.3.2, §15.5.2
- [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html), [RFC 6585](https://www.rfc-editor.org/rfc/rfc6585.html), [RFC 6750](https://www.rfc-editor.org/rfc/rfc6750.html)
- [draft-ietf-httpapi-idempotency-key-header-09](https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/)
- [OpenAPI 3.1.1](https://spec.openapis.org/oas/v3.1.1.html) (บางส่วนอ่านเป็นสรุปเพราะหน้ายาวเกินที่ดึงได้ ส่วนที่ใช้ตัดสินคือ discriminator, Parameter, Schema `examples` และ Info)
- [ธปท. Market conduct supervision](https://www.bot.or.th/th/our-roles/financial-institutions/market-conduct-supervision.html)
- [ฐานเศรษฐกิจ: สำนักบริหารการทะเบียนแจง Laser ID](https://www.thansettakij.com/politics/651988) (ข่าว ไม่ใช่แหล่งทางการ)
