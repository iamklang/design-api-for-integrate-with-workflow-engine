package com.example.debitcard.api;

import com.example.debitcard.application.*;
import com.example.debitcard.application.DebitCardProperties;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One place that turns an exception into an RFC 9457 body plus headers. The same bytes are sent on the first
 * call and stored for replay, so a replayed 4xx is identical. `status` always equals the HTTP status.
 */
@Component
class Problems implements ProblemRenderer {

    record Rendered(int status, String body, HttpHeaders headers) {
    }

    private final String base;
    private final JsonMapper jsonMapper;

    Problems(DebitCardProperties properties, JsonMapper jsonMapper) {
        this.base = properties.problemBaseUri();
        this.jsonMapper = jsonMapper;
    }

    Optional<Rendered> render(Throwable e) {
        HttpHeaders h = new HttpHeaders();
        return Optional.ofNullable(switch (e) {
            case InvalidPayloadException x -> of(ProblemType.INVALID_PAYLOAD, x.getMessage(),
                    Map.of("errors", x.problems()), h);
            case UnknownActionException x -> of(ProblemType.UNKNOWN_ACTION, x.getMessage(), Map.of(), h);
            case IdempotencyKeyMissingException x -> of(ProblemType.IDEMPOTENCY_KEY_MISSING, x.getMessage(), Map.of(), h);
            case InvalidIdempotencyKeyException x -> of(ProblemType.INVALID_IDEMPOTENCY_KEY, x.getMessage(), Map.of(), h);
            case UnknownClientException x -> {
                h.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"debit-card\", error=\"invalid_token\"");
                yield of(ProblemType.UNAUTHORIZED, x.getMessage(), Map.of(), h);
            }
            case StepUpRequiredException x -> {
                // RFC 9470 §3
                h.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"insufficient_user_authentication\", acr_values=\""
                        + x.acrValues() + "\", max_age=" + x.maxAgeSeconds());
                yield of(ProblemType.STEP_UP_REQUIRED, x.getMessage(), Map.of(), h);
            }
            case ActionForbiddenException x -> of(ProblemType.FORBIDDEN_ACTION, x.getMessage(), Map.of(), h);
            case ApplicationNotFoundException x -> of(ProblemType.NOT_FOUND, x.getMessage(), Map.of(), h);
            case ActionNotAllowedNowException x -> {
                Map<String, Object> ext = new LinkedHashMap<>();
                ext.put("currentStatus", x.currentStatus().name());
                ext.put("allowedActions", x.allowedActions());
                yield of(ProblemType.ACTION_NOT_ALLOWED, x.getMessage(), ext, h);
            }
            case RequestInProgressException x -> of(ProblemType.IDEMPOTENCY_REQUEST_IN_PROGRESS, x.getMessage(), Map.of(), h);
            case PreconditionFailedException x -> {
                if (x.currentVersion() != null) {
                    h.setETag(IfMatch.etagOf(x.currentVersion()));
                }
                yield of(ProblemType.PRECONDITION_FAILED, x.getMessage(), Map.of(), h);
            }
            case OptimisticLockingFailureException x -> of(ProblemType.PRECONDITION_FAILED,
                    "The application was changed by another request. Read it and retry with the new ETag.", Map.of(), h);
            case IdempotencyKeyReusedException x -> of(ProblemType.IDEMPOTENCY_KEY_REUSED, x.getMessage(), Map.of(), h);
            case PreconditionRequiredException x -> of(ProblemType.PRECONDITION_REQUIRED, x.getMessage(), Map.of(), h);
            case DependencyUnavailableException x -> {
                h.set(HttpHeaders.RETRY_AFTER, Long.toString(x.retryAfterSeconds()));
                yield of(ProblemType.DEPENDENCY_UNAVAILABLE, x.getMessage(), Map.of(), h);
            }
            default -> null;
        });
    }

    Rendered of(ProblemType type, String detail, Map<String, ?> extensions, HttpHeaders headers) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", base + type.slug);
        body.put("title", type.title);
        body.put("status", type.status);
        if (detail != null) {
            body.put("detail", detail);
        }
        body.putAll(extensions);
        return new Rendered(type.status, jsonMapper.writeValueAsString(body), headers);
    }

    Rendered invalid(String detail, List<InvalidPayloadException.FieldProblem> errors) {
        return of(ProblemType.INVALID_PAYLOAD, detail, Map.of("errors", errors), new HttpHeaders());
    }

    /** Final outcomes are stored under the Idempotency-Key: 4xx except 409 in-progress. Never 503 or 5xx. */
    @Override
    public Optional<StoredResponse> renderFinal(RuntimeException e) {
        if (e instanceof RequestInProgressException || e instanceof DependencyUnavailableException) {
            return Optional.empty();
        }
        return render(e).map(r -> new StoredResponse(r.status(), "application/problem+json", r.body(),
                r.headers().getETag(), null));
    }
}
