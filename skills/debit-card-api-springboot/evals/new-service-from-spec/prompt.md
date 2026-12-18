---
tags: [skill-creator]
max_turns: 150
timeout_seconds: 3600
allowed_tools: [Read, Glob, Grep, Skill, Write, Edit, Bash]
---

ทำ Spring Boot implementation ตาม spec debit card application v0.15.0 เป็น project ใหม่ในโฟลเดอร์ debit-card-service ใช้ package com.bank.cards (Boot 4.1.3, Java 21, Maven) ยังไม่มี risk engine กับ DOPA ตัวจริง ใช้ stub ไปก่อน เขียน test และพิสูจน์ว่าตรง spec จริง
