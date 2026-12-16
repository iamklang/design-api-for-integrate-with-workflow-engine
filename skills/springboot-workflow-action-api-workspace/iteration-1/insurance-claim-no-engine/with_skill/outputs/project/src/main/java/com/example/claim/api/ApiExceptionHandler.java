package com.example.claim.api;

import com.example.claim.application.ActionForbiddenException;
import com.example.claim.application.IdempotencyKeyReusedException;
import com.example.claim.application.InvalidPayloadException;
import com.example.claim.application.ClaimNotFoundException;
import com.example.claim.application.PreconditionFailedException;
import com.example.claim.application.UnknownActionException;
import com.example.claim.application.VersionPrecondition;
import com.example.claim.domain.ActionNotAllowedException;
import com.example.claim.domain.ClaimRuleViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Every error is RFC 9457 application/problem+json with a stable "type". */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unknownAction(UnknownActionException e) {
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, ProblemTypes.UNKNOWN_ACTION, "Unknown action", e.getMessage());
        p.setProperty("supportedActions", e.supportedActions());
        return ResponseEntity.of(p).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> invalidPayload(InvalidPayloadException e) {
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, ProblemTypes.INVALID_PAYLOAD, "Invalid request payload", e.getMessage());
        p.setProperty("errors", e.problems());
        return ResponseEntity.of(p).build();
    }

    /** A rule that needs the claim's state (approvedAmount > amount): same shape as a field validation error. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> ruleViolated(ClaimRuleViolationException e) {
        return ResponseEntity.of(invalid(List.of(Map.of(
                "pointer", "/data/" + e.field(),
                "detail", e.getMessage())))).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notAllowed(ActionNotAllowedException e) {
        ProblemDetail p = problem(HttpStatus.CONFLICT, ProblemTypes.ACTION_NOT_ALLOWED, "Action not allowed in current status", e.getMessage());
        p.setProperty("action", e.action());
        p.setProperty("currentStatus", e.currentStatus());
        return ResponseEntity.of(p).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> forbidden(ActionForbiddenException e) {
        return ResponseEntity.of(problem(HttpStatus.FORBIDDEN, ProblemTypes.FORBIDDEN_ACTION, "Forbidden", e.getMessage())).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notFound(ClaimNotFoundException e) {
        return ResponseEntity.of(problem(HttpStatus.NOT_FOUND, ProblemTypes.NOT_FOUND, "Not found", e.getMessage())).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> preconditionRequired(PreconditionRequiredException e) {
        return ResponseEntity.of(problem(HttpStatus.PRECONDITION_REQUIRED, ProblemTypes.PRECONDITION_REQUIRED, "Precondition required", e.getMessage())).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> stale(PreconditionFailedException e) {
        ProblemDetail p = problem(HttpStatus.PRECONDITION_FAILED, ProblemTypes.STALE_VERSION, "Stale version", e.getMessage());
        return ResponseEntity.of(p).eTag(VersionPrecondition.etagOf(e.currentVersion())).build();
    }

    /** Another request changed the row between our read and our UPDATE ... WHERE version = ? */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> lostRace(OptimisticLockingFailureException e) {
        return ResponseEntity.of(problem(HttpStatus.PRECONDITION_FAILED, ProblemTypes.STALE_VERSION, "Stale version",
                "The claim was changed by another request; GET it again and retry")).build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> keyReused(IdempotencyKeyReusedException e) {
        return ResponseEntity.of(problem(HttpStatus.UNPROCESSABLE_CONTENT, ProblemTypes.IDEMPOTENCY_KEY_REUSED, "Idempotency key reused", e.getMessage())).build();
    }

    /** Two requests with the same Idempotency-Key raced; the loser hits the primary key of idempotency_record. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> concurrent(DataIntegrityViolationException e) {
        return ResponseEntity.of(problem(HttpStatus.CONFLICT, ProblemTypes.CONCURRENT_REQUEST, "Concurrent request",
                "A request with the same Idempotency-Key is being processed; retry later")).build();
    }

    /**
     * Built-in MVC method validation (Spring 6.1+). Because act() has a constraint directly on a parameter
     * (@Pattern on Idempotency-Key), errors of @Valid @RequestBody also arrive here, not as
     * MethodArgumentNotValidException. Body errors get a JSON Pointer, header errors get the header name.
     */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex, HttpHeaders headers,
                                                                            HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = new ArrayList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            RequestHeader header = result.getMethodParameter().getParameterAnnotation(RequestHeader.class);
            if (result instanceof ParameterErrors pe) {
                pe.getFieldErrors().forEach(fe -> errors.add(Map.of(
                        "pointer", "/" + fe.getField().replace('.', '/'),
                        "detail", String.valueOf(fe.getDefaultMessage()))));
            } else {
                String name = header != null ? header.name() : result.getMethodParameter().getParameterName();
                result.getResolvableErrors().forEach(err -> errors.add(Map.of(
                        header != null ? "header" : "parameter", String.valueOf(name),
                        "detail", String.valueOf(err.getDefaultMessage()))));
            }
        }
        return ResponseEntity.of(invalid(errors)).build();
    }

    /** Raised instead of the above when no parameter of the method carries a direct constraint. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> Map.of("pointer", "/" + fe.getField().replace('.', '/'),
                        "detail", String.valueOf(fe.getDefaultMessage())))
                .toList();
        return ResponseEntity.of(invalid(errors)).build();
    }

    /** A missing Idempotency-Key would otherwise get Spring's default ProblemDetail without a "type". */
    @Override
    protected ResponseEntity<Object> handleServletRequestBindingException(ServletRequestBindingException ex, HttpHeaders headers,
                                                                          HttpStatusCode status, WebRequest request) {
        if (ex instanceof MissingRequestHeaderException missing) {
            return ResponseEntity.of(invalid(List.of(Map.of(
                    "header", missing.getHeaderName(),
                    "detail", "is required")))).build();
        }
        return super.handleServletRequestBindingException(ex, headers, status, request);
    }

    private static ProblemDetail invalid(List<Map<String, String>> errors) {
        ProblemDetail p = problem(HttpStatus.BAD_REQUEST, ProblemTypes.INVALID_PAYLOAD, "Invalid request", "Request is invalid");
        p.setProperty("errors", errors);
        return p;
    }

    private static ProblemDetail problem(HttpStatus status, URI type, String title, String detail) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detail);
        p.setType(type);
        p.setTitle(title);
        return p;
    }
}
