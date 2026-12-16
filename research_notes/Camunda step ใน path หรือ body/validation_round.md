# Validation round (2026-12-15)

Corrected in the report:
- Camunda businessId: not start-event-only. Docs: "an additional filter constraint on top of the message name and correlation key"; non-start needs correlation key ("Business ID alone is not sufficient to correlate to a non-start subscription"). https://docs.camunda.io/docs/components/concepts/messages/
- @ApplicationModuleListener: docs call it "a shortcut"; equivalence not stated. Republish "can be enabled". Resubmit API: IncompleteEventPublications.resubmitIncompletePublications(ResubmissionOptions) (since 2.0), FailedEventPublications.resubmit(ResubmissionOptions). https://docs.spring.io/spring-modulith/reference/events.html
- Jackson 3 migration guide: FAIL_ON_UNKNOWN_PROPERTIES "(disabled in 3.0)". https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md
- OAS 3.1.1: §4.8.24.4.1 MUST refers to "the discriminator field"; §4.8.25.1 SHOULD — wording softened.
- Apigee: first matching flow "per segment"; VerifyAccessToken Scope is hard-coded, passes on any one scope; Quota counter per policy name only without API products (with products: per operation).
- oasdiff: pkg.go.dev shows v1.45.0 but warns it may not be the module's latest.
- Idempotency draft-09: 422 SHOULD applies only when the resource fingerprints payloads.
- Camunda correlate-message spec lists 200/400/403/404/500/503; no-match case not described.

Measured locally (Spring Boot 4.1.3, scratchpad exp/Exp5Test):
- `@PutMapping("/apps/{id}/rx/{step:personal-info|income|documents}")`: `income` → 200; `foo` and `INCOME` → 404 NoResourceFoundException, detail "No static resource apps/1/rx/foo."
- Unknown JSON field: default → 200 (ignored); with `spring.jackson.deserialization.fail-on-unknown-properties=true` → 400 HttpMessageNotReadableException, detail "Failed to read request".

Confirmed (no change): OAS concrete-before-templated paths; discriminator hint/MUST NOT change validation; openapi-generator spring oneOf ✗, useOneOfInterfaces default true, useSpringBoot4; networknt 3.0.9 (Jackson 3/Java 17+); Zalando #108/#112/#138/#141/#240; Spring Security "only matches paths", first match, {name} extraction; @EnableMethodSecurity; ObjectOptimisticLockingFailureException extends OptimisticLockingFailureException; JacksonException extends RuntimeException; PR #5025 (3.x); Camunda publish/correlate semantics, message uniqueness; complete-user-task 204/400/404/409/503/504; starter bundles Boot 4.1.x; ExtractVariables application/json; OTel http.route MUST; Kubernetes /status and CSR approval; Stripe error codes; GitHub merge 405/409/422; AWS SendTaskSuccess 400s.

Unverifiable this round: Jira REST v3 page (fetch truncated); springdoc one-of-as-ref and polymorphic-converter default (not in FAQ portion read); MatchesPath case sensitivity; @EnableAsync for @ApplicationModuleListener.
