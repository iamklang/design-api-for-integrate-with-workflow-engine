# Conformance contract

`scripts/conformance.py` drives a running server over HTTP. It can only test business outcomes (high risk, DOPA mismatch, a slow dependency) if the server's test doubles behave predictably. Any implementation, the reference or the user's own, must provide the following under a test-only profile (the reference calls it `conformance`).

## Tokens

- **Signing.** HS256 JWTs signed with a shared secret. Default: `conformance-secret-0123456789abcdef-0123456789`; override with `--secret`. The secret must be at least 256 bits for Nimbus.
- **Claims the script sends:**
  - `sub`: the customer id
  - `roles`: list, e.g. `["CUSTOMER"]`
  - `client_id`: `mobile-app`, or `--client-id`
  - `iat`, `exp` (+15 min), `auth_time` (now, or older for the stale step-up test)
  - `acr`: `urn:bank:acr:mfa` for MFA tokens
- **What the server must do with them:**
  - map `client_id` → channel; `mobile-app` must be known
  - reject an unknown client with 401 `invalid_token`
  - reject a bad signature with 401 `error="invalid_token"`

## Stubs

| Port | Input | Behaviour |
|---|---|---|
| Risk engine | customer id contains `high` | `HIGH` |
| | contains `flaky` | first call per customer slower than the risk budget, later calls normal |
| | contains `lag` | 1.5 s, then `LOW` (inside the 3 s budget; used for the in-progress test) |
| | contains `slow` | always slower than the budget (not used by the script; for manual checks) |
| | anything else | `LOW`, `ruleSetVersion` non-empty |
| DOPA | laser code `JT0000000000` | `NOT_MATCHED` |
| | laser code starting `SL` | slower than the budget |
| | anything else | `MATCHED` |
| Account directory | account `0000000000` | not owned by the caller |
| | any other account | owned |

**Other settings the script expects:**
- Deprecation headers enabled in this profile, so their format is tested. With them off, the script prints a WARN instead.
- Application TTL 30 days, or pass `--ttl-days`.
- Server time budget: a 503 must come back within 8.5 s.

## Running

```bash
java -jar target/*.jar --spring.profiles.active=conformance --server.port=18080 &
python3 scripts/conformance.py --base-url http://localhost:18080/v1
```

Useful options:
- `--only auth,create,read,guards,happy,rejections,dependency,in_progress,cancel` runs a subset.
- `--spec path` uses another copy of the spec (YAML needs PyYAML; JSON needs nothing).

The run takes about 10 s: one 503 test waits for the 3 s risk budget, and the in-progress test waits 1.5 s.

## Reading the output

- Each line is `PASS name` or `FAIL name [response]`. The name says which rule; the bracket shows the status and the start of the body.
- **Checks on every response.** Some checks run on every response rather than in one scenario: `Cache-Control: no-store`, problem shape against the catalog, schema validation, no personal data values. They can fail many times from one bug, so fix the first and rerun.
- **Schema validation needs `jsonschema` ≥ 4.18** (`pip install jsonschema`). Without it the script says so with a WARN and still runs the other checks.
- **A crash inside one scenario** is reported as `FAIL scenario X ran to the end` and the other scenarios still run. A crash usually means an earlier step returned something unexpected (e.g. create failed), so look at the first FAIL above it.

## What it covers, and what it does not

**Covered:**
- 401 challenges
- create (validation, ownership, masking, expiry, replay, 422, scoping)
- read and visibility
- 428 and 412 (weak and stale)
- unknown action, strict envelope and data, check order
- 409 with `allowedActions`
- step-up (missing, stale, before role)
- the full happy path with document fetch, digest and caching checks
- PDPA purpose rules, citizen-id check digit, no echo of values
- DOPA mismatch and the third mismatch, HIGH risk
- replay, key-order independence, 4xx stored and replayed
- 503 not stored, in-progress 409, cancel, `If-Match: *`
- deprecation headers

**Not covered:**
- Expiry after 30 days. Covered by the JUnit test with a `MutableClock`.
- The circuit breaker opening.
- Crash takeover of an `IN_PROGRESS` row.
- The 24 h key retention.
- Concurrent lost-update races between phase 1 and phase 2.
- Real adapters.

The Arazzo flows in `assets/spec/debit-card-application.arazzo.yaml` describe the same happy path and guard rails, for teams that run an Arazzo runner.
