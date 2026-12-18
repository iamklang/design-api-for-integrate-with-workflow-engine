package com.example.debitcard.application;

import java.util.List;

/** 400 invalid-payload. `detail` and each problem's detail name the field, never its value (spec PII rule). */
public class InvalidPayloadException extends RuntimeException {

    public record FieldProblem(String pointer, String detail) {
    }

    private final List<FieldProblem> problems;

    public InvalidPayloadException(String detail, List<FieldProblem> problems) {
        super(detail);
        this.problems = List.copyOf(problems);
    }

    public static InvalidPayloadException at(String pointer, String detail) {
        return new InvalidPayloadException("The request data is invalid.", List.of(new FieldProblem(pointer, detail)));
    }

    public List<FieldProblem> problems() {
        return problems;
    }
}
