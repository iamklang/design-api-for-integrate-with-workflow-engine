---
type: llm
focus: trace
weight: 1
---

A 503 from a slow dependency is not stored under the Idempotency-Key: a retry with the same key runs again (checked by the conformance run or a test).
