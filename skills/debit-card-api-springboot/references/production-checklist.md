# Before go-live

The reference implementation passes the spec, but several values are placeholders by design (spec "Assumptions" and "Regulatory points not verified against official text"). Report whichever of these still apply to the user's project.

## Replace test doubles
- **Risk engine adapter** for `application.port.RiskEngine`. HTTP client timeouts must be below 3 s. It must be read-only (the spec says a repeated check is safe). Return the engine's rule set or model version as `ruleSetVersion`.
- **DOPA adapter** for `DopaVerifier`. Timeouts below 5 s. Convert the Gregorian `dateOfBirth` to the format DOPA expects (unconfirmed: Buddhist Era or Gregorian). Map "normal/abnormal" to `MATCHED`/`NOT_MATCHED`, and return DOPA's transaction reference if it has one. Never log the inputs.
- **Account directory** against core banking.
- **Remove the stub classes from the production artifact**, or make sure `debitcard.stubs.enabled` cannot be set in production.

## Security
- Set `spring.security.oauth2.resourceserver.jwt.issuer-uri` (and audience validation) for the bank's identity provider. Never set `debitcard.security.test-hmac-secret` outside tests.
- Confirm the `acr` value the identity provider issues for MFA and the 300 s `max_age`.
- Confirm the claim that carries roles (`roles` here) and the OAuth client ids behind each channel (`debitcard.channels`).

## Data and operations
- Replace `ddl-auto: update` with Flyway or Liquibase migrations for:
  - `debit_card_application`
  - `pdpa_consent_purpose`
  - `idempotency_record` (TEXT/CLOB response body)
- Retention: how long step evidence and consent records are kept (bank policy). Idempotency rows are purged after 24 h.
- Access logs: method, path, status and `Idempotency-Key` only. Check that no gateway, APM agent or request-logging filter records bodies of `/actions` and create.
- Several instances:
  - The expiry job is safe to run on every node (each expiry is its own transaction with optimistic locking), but consider ShedLock to avoid duplicate work.
  - The circuit breaker state is per node.

## Spec placeholders
- `application-ttl` (30 days).
- The market conduct and PDPA document texts in `resources/documents/` and their versions.
- `problem-base-uri`: publish an HTML page for each problem type (RFC 9457 §4) at the real host.
- Deprecation dates and the migration guide link. Turn the headers on only when `/v2` ships.
- If DOPA is often slower than 5 s, the spec suggests switching `VERIFY_DOPA` to 202 Accepted with a `VERIFYING_DOPA` status.

## Compliance (spec marks these unverified)
- **PDPA:** contract basis versus consent for card issuance. This might change step 3 and the `CARD_ISSUANCE` purpose.
- **AML/CDD:** whether `HIGH` risk must be refused or referred (a `REFERRED` status).
- **BoT market conduct:** which document must be shown, what evidence is required (device or IP?) and for how long.
- **DOPA:** exact input fields and formats, and whether a reference id is returned.

## Workflow engine (optional)
The spec mentions a Camunda timer boundary event for expiry. To hand milestones to Camunda 8, publish a domain event in phase 2 and relay it after commit through a Spring Modulith outbox. The `springboot-workflow-action-api` skill has a tested pattern for this.
