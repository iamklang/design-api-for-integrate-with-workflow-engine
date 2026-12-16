# Validation of the "common endpoint" section (2026-12-15)

| Claim | Verdict | Source |
|---|---|---|
| OAS discriminator is a hint, MUST NOT change validation outcome; only with oneOf/anyOf/allOf | TRUE | https://spec.openapis.org/oas/v3.1.1.html#discriminator-object |
| OAS cannot tie a path parameter to the body schema (mapping uses payload property value) | TRUE | https://spec.openapis.org/oas/v3.1.1.html#options-for-mapping-values-to-schemas |
| AIP-136: resource-based custom method path var must be `name`, the only variable | TRUE (must) | https://google.aip.dev/136 |
| AIP-136: own request message per custom method | TRUE but SHOULD | https://google.aip.dev/136 |
| Azure: discriminator for polymorphism | TRUE (DO, #json-use-discriminator-for-polymorphism); `kind` is only a naming recommendation; extensible enum is SHOULD (#json-polymorphism-kind-extensible) | https://github.com/microsoft/api-guidelines/blob/vNext/azure/Guidelines.md |
| Spring HATEOAS builds HAL-FORMS properties from the request body type + Bean Validation | TRUE (3.1.2, §4.2); no mention of polymorphic bodies | https://docs.spring.io/spring-hateoas/docs/current/reference/html/ |
| HAL-FORMS cannot express a union | UNVERIFIED — spec site failed TLS (rwcbook.com) | https://rwcbook.github.io/hal-forms/ |
| springdoc #3103 / #2655 "still open" | FALSE — #3103 closed 2025-10-30 (invalid), #2655 closed 2024-09-22 (not reproducible) | GitHub issues |
| Spring MVC `uri` key is the handler's URI pattern | TRUE ("URI pattern for the matching handler if available") | https://docs.spring.io/spring-framework/reference/integration/observability.html |
| Per-step authorization impossible with `/steps/{step}` | FALSE — Spring Security matches paths and can capture `{name}` for `access(...)`; only body-based dispatch (level B) is out of reach ("Spring Security only matches paths") | https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html |
| Gateway per-step policies impossible with generic endpoint | FALSE for level A — Apigee `MatchesPath` with `*` per path element; level B needs ExtractVariables JSONPath (application/json only) | https://docs.cloud.google.com/apigee/docs/api-platform/fundamentals/flow-variables-and-conditions , https://docs.cloud.google.com/apigee/docs/api-platform/reference/policies/extract-variables-policy |
