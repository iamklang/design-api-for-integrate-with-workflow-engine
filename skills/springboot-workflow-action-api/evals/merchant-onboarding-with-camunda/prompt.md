---
tags: [skill-creator]
max_turns: 120
timeout_seconds: 3600
allowed_tools: [Read, Glob, Grep, Skill, Write, Edit, Bash]
---

สร้าง Spring Boot 4.1.3 project ใหม่ (Java 21, Maven) สำหรับ API workflow ของ merchant onboarding: ร้านค้า (role MERCHANT) เปิดคำขอ แล้ว submit ข้อมูลทีละ step คือ business info (ชื่อร้าน, เลขทะเบียนนิติบุคคล 13 หลัก), bank account (รหัสธนาคาร, เลขบัญชี 10-12 หลัก), KYC documents (รายการ document id อย่างน้อย 1) แล้ว SUBMIT ในขั้นสุดท้าย (ต้องยอมรับเงื่อนไข). ร้านค้า WITHDRAW ได้ก่อน submit ส่วน reviewer (role REVIEWER) REJECT ได้หลัง submit พร้อมเหตุผล. อยากได้ endpoint เดียวที่รับ action ใน body และเมื่อ SUBMIT หรือ REJECT ให้แจ้ง Camunda 8 (camunda-spring-boot-starter 8.10.0). เขียน test ให้ครบและรัน test ให้ผ่าน เครื่องนี้ offline ให้ใช้ mvn -o (dependency อยู่ใน ~/.m2 แล้ว รวม spring-modulith 2.2.0) ใช้ H2 สำหรับ test
