package com.example.merchant.application;

import java.util.List;

public class InvalidPayloadException extends RuntimeException {

    /** pointer is a JSON Pointer (RFC 6901) into the request body, e.g. /data/monthlyIncome */
    public record FieldProblem(String pointer, String detail) {
    }

    private final List<FieldProblem> problems;

    public InvalidPayloadException(List<FieldProblem> problems) {
        super("Request payload is invalid");
        this.problems = List.copyOf(problems);
    }

    public List<FieldProblem> problems() { return problems; }
}
