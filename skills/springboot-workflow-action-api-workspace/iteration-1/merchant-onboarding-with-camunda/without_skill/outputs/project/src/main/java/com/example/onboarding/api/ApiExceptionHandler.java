package com.example.onboarding.api;

import com.example.onboarding.domain.ActionForbiddenException;
import com.example.onboarding.domain.ApplicationNotFoundException;
import com.example.onboarding.domain.InvalidStateTransitionException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * RFC 9457 problem details. Validation (400) and unreadable body / unknown action (400) are handled by
 * {@link ResponseEntityExceptionHandler}; workflow errors are mapped here.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(ApplicationNotFoundException.class)
    ProblemDetail notFound(ApplicationNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler(ActionForbiddenException.class)
    ProblemDetail forbidden(ActionForbiddenException ex) {
        return problem(HttpStatus.FORBIDDEN, "ACTION_FORBIDDEN", ex.getMessage());
    }

    @ExceptionHandler(InvalidStateTransitionException.class)
    ProblemDetail conflict(InvalidStateTransitionException ex) {
        return problem(HttpStatus.CONFLICT, ex.code(), ex.getMessage());
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail concurrentUpdate(OptimisticLockingFailureException ex) {
        return problem(HttpStatus.CONFLICT, "CONCURRENT_UPDATE",
                "The application was changed by another request; reload and retry");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badRequest(IllegalArgumentException ex) {
        return problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", ex.getMessage());
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
