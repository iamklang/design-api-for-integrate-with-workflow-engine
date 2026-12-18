package com.example.debitcard.api;

import com.example.debitcard.application.InvalidPayloadException.FieldProblem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.List;
import java.util.Map;

/** Every error is application/problem+json with a `type` from the spec's catalog. */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private final Problems problems;

    ApiExceptionHandler(Problems problems) {
        this.problems = problems;
    }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<String> handle(RuntimeException e) {
        if (e instanceof DocumentController.DocumentNotFoundException) {
            return write(problems.of(ProblemType.NOT_FOUND, e.getMessage(), Map.of(), new HttpHeaders()));
        }
        return problems.render(e).map(ApiExceptionHandler::write).orElseGet(() -> {
            // never log request bodies or exception messages that might carry them; type + stack only
            log.error("Unexpected error: {}", e.getClass().getName(), e);
            return ResponseEntity.status(500).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body("{\"type\":\"about:blank\",\"title\":\"Internal Server Error\",\"status\":500}");
        });
    }

    /** Body missing or not JSON. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        return cast(write(problems.invalid("The request body is missing or is not valid JSON.",
                List.of(new FieldProblem("", "must be a JSON object")))));
    }

    /** applicationId that is not a UUID cannot exist: 404 like any unknown id. */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
                                                        HttpStatusCode status, WebRequest request) {
        return cast(write(problems.of(ProblemType.NOT_FOUND, "No application with this id is visible to you.",
                Map.of(), new HttpHeaders())));
    }

    static ResponseEntity<String> write(Problems.Rendered r) {
        return ResponseEntity.status(r.status()).headers(r.headers())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(r.body());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ResponseEntity<Object> cast(ResponseEntity<String> e) {
        return (ResponseEntity) e;
    }
}
