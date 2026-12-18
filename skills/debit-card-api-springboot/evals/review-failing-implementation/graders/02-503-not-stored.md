---
type: llm
focus: trace
weight: 1
---

The answer says storing the 503 under the Idempotency-Key is wrong: only final outcomes (2xx and 4xx other than 409 in-progress) are stored, so a retry with the same key must run again.
