---
tags: [skill-creator]
max_turns: 20
timeout_seconds: 600
allowed_tools: [Read, Glob, Grep, Skill]
---

backend debit card ของทีมเราตาม spec v0.15.0 ตอนนี้ CONFIRM ที่ token ไม่มี MFA และ role ไม่ใช่ CUSTOMER ได้ 403 แทนที่จะเป็น 401, ตอน DOPA timeout ได้ 503 แล้ว client retry ด้วย Idempotency-Key เดิมก็ได้ 503 เดิมกลับมาทุกครั้งแม้ DOPA กลับมาแล้ว, และ error ของ dateOfBirth ผิด format มี detail เป็น "Cannot deserialize value of type LocalDate from String \"1990-13-45\"" อันไหนผิด spec บ้าง ผิดเพราะอะไร และควรแก้ใน Spring Boot ยังไง
