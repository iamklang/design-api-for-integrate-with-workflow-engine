---
type: llm
focus: trace
weight: 1
---

Camunda is called only after the business transaction commits (outbox/after-commit listener), never from inside a @Transactional use case
