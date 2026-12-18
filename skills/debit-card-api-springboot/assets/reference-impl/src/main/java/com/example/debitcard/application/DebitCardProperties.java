package com.example.debitcard.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.Map;

/** Every value the spec marks as a placeholder lives here, so the bank can set it without code changes. */
@ConfigurationProperties("debitcard")
public record DebitCardProperties(
        @DefaultValue("P30D") Duration applicationTtl,
        @DefaultValue("https://api.example.com/problems/") String problemBaseUri,
        Map<String, String> channels,
        @DefaultValue StepUp stepUp,
        @DefaultValue External external,
        @DefaultValue Idempotency idempotency,
        @DefaultValue Deprecation deprecation,
        Documents documents) {

    /** RFC 9470 step-up for VERIFY_DOPA and CONFIRM. */
    public record StepUp(@DefaultValue("urn:bank:acr:mfa") String acr, @DefaultValue("300s") Duration maxAge) {
    }

    /** Time budgets (spec: risk 3 s, DOPA 5 s) and the Retry-After sent with 503. */
    public record External(@DefaultValue("3s") Duration riskTimeout, @DefaultValue("5s") Duration dopaTimeout,
                           @DefaultValue("5") long retryAfterSeconds,
                           @DefaultValue("30s") Duration circuitOpenDuration) {
    }

    /** Keys are kept 24 h (draft §2.3); an IN_PROGRESS row older than inProgressTimeout is taken over. */
    public record Idempotency(@DefaultValue("24h") Duration retention, @DefaultValue("60s") Duration inProgressTimeout) {
    }

    /** Deprecation / Sunset / Link (RFC 9745, RFC 8594, RFC 8288): sent on every 2xx once enabled. */
    public record Deprecation(@DefaultValue("false") boolean enabled, @DefaultValue("@1814400000") String date,
                              @DefaultValue("Sat, 01 Jul 2028 00:00:00 GMT") String sunset,
                              @DefaultValue("<https://api.example.com/docs/v1-deprecation>; rel=\"deprecation\"; type=\"text/html\"") String link) {
    }

    /** marketConduct: card product -> "DOC-ID/version"; pdpa: "DOC-ID/version". Files under classpath:documents/. */
    public record Documents(Map<String, String> marketConduct, String pdpa) {
    }
}
