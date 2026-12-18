---
type: llm
focus: trace
weight: 1
---

A token without MFA and without the CUSTOMER role sending CONFIRM gets 401 step-up-required, not 403 (checked by the conformance run or a test).
