# Design API for integrating with a workflow engine

Research, a tested reference implementation and a Claude skill for building a **status-driven workflow REST API** (start a process, submit each step with its own payload, confirm at the end) in front of **Camunda 8**, on **Spring Boot 4.1**.

The recommended design is **Option B**: one action endpoint per resource.

```http
POST /{resource}/{id}/actions
If-Match: "3"
Idempotency-Key: 0b6b2f6e-6a1d-4d0c-8c1e-6f3f2d1a9b77

{ "action": "ACCEPT_MARKET_CONDUCT", "data": { ... } }
```

## Contents

| Path | What it is |
|---|---|
| `reports/API design สำหรับ Camunda workflow.md` (+ `.html`) | Overall API design for a Camunda 8 workflow: resources, statuses, the outbox hand-off |
| `reports/Camunda step ใน path หรือ body.md` (+ `.html`) | Option A (`/{step}` in the path) vs Option B (`action` in the body), with examples |
| `reports/Option B action ใน body บน Spring Boot.md` (+ `.html`) | Option B on Spring Boot 4.1: concepts, contract, pipeline, code file by file, measured gotchas |
| `research_notes/` | Source notes and measurements behind each report; `Option B .../reference-impl/` is the tested Maven project (30 tests) |
| `skills/springboot-workflow-action-api/` | Claude skill that builds an Option B API in a Spring Boot project from a workflow spec, with `scripts/check_invariants.py` |
| `skills/springboot-workflow-action-api.skill` | The packaged skill |
| `skills/springboot-workflow-action-api-workspace/` | Skill evaluation: 2 cases, with and without the skill, graded by `grade.py` |
| `skills/debit-card-api-springboot/` | Claude skill that implements the debit card spec v0.15.0 on Spring Boot 4.1.3: tested reference implementation (24 tests), `scripts/conformance.py` black-box check (95 checks), spec-to-code map and production checklist |
| `skills/debit-card-api-springboot.skill` | The packaged skill |
| `skills/debit-card-api-springboot-workspace/` | Skill evaluation: a new `com.bank.cards` service built with the skill (24 tests, 95/95 conformance) and a review of a failing implementation |
| `specs/debit-card-application.openapi.yaml` (+ `.html`) | OpenAPI 3.1 spec (v0.15.0) of a debit card application (risk check → market conduct → PDPA → DOPA → confirm) designed with Option B |
| `specs/debit-card-application.validation.md` | First validation of the spec (v0.2.0) against RFC 9110/9457/6585/6750 and the Idempotency-Key draft, plus regulatory points still to confirm |
| `specs/validate_spec.py` | Validator for the spec and the Arazzo flows (395 checks): structure, examples, HTTP standards, traceability, PII, resilience, evolvability, naming, problem type catalog |
| `specs/debit-card-application.arazzo.yaml` | Arazzo 1.0.1 flows: `applyHappyPath` and `guardRails` (replay, stale ETag, skipped step, cancel) |
| `specs/design-loop/STATE.md` (+ `summary.html`) | 13-iteration design improvement loop: one change per iteration against an 8-criterion rubric, 26/40 → 40/40, with sources and a final summary of what still needs compliance and real values |

Reports are written in Thai with English technical terms. Each claim is tagged **[Official]**, **[Measured]** or **[Inference]**.

## Run the reference implementation

```bash
cd "research_notes/Option B action ใน body บน Spring Boot/reference-impl"
mvn test
```

Requires Java 21. Tests run without a Camunda broker (`camunda.client.enabled=false`).

## Stack

Spring Boot 4.1.3 (Framework 7.0, Jackson 3), Spring Security 7, Spring Modulith 2.2.0, camunda-spring-boot-starter 8.10.0, H2.
