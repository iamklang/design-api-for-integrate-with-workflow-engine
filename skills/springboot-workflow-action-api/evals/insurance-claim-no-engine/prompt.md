---
tags: [skill-creator]
max_turns: 120
timeout_seconds: 3600
allowed_tools: [Read, Glob, Grep, Skill, Write, Edit, Bash]
---

ช่วยทำ claim API บน spring boot 4.1.3 (java 21, maven, เครื่อง offline ใช้ mvn -o ได้ dependency มีใน ~/.m2) เป็น project ใหม่: status DRAFT -> SUBMITTED -> UNDER_REVIEW -> APPROVED หรือ REJECTED. claimant ทำ SUBMIT_CLAIM (policyNumber, incidentDate ต้องเป็นวันในอดีต, amount มากกว่า 0) และ ADD_EVIDENCE (fileIds) ได้ตอน DRAFT หรือ SUBMITTED. adjuster ทำ START_REVIEW, APPROVE (approvedAmount ไม่เกิน amount ที่ขอ) และ REJECT (reason). client ต้องรู้ว่าตอนนี้ทำ action อะไรได้บ้าง. ยังไม่มี workflow engine. ต้องกัน double submit จาก mobile ที่ retry และกัน lost update ตอนสอง adjuster แก้พร้อมกัน. เขียน test แล้วรันให้ผ่าน
