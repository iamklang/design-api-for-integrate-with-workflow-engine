package com.example.debitcard.application;

import com.example.debitcard.application.InvalidPayloadException.FieldProblem;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Second phase of Option B: bind a JSON object to the record the action expects, then run Bean Validation.
 * A strict copy of the Boot mapper rejects fields that belong to another action (Jackson 3 ignores unknown
 * fields by default). Error details name the field and never echo the value (spec PII rule), so Jackson's
 * own messages, which quote the input, are replaced.
 */
@Component
public class PayloadReader {

    private final JsonMapper strictMapper;
    private final Validator validator;

    public PayloadReader(JsonMapper jsonMapper, Validator validator) {
        this.strictMapper = jsonMapper.rebuild()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .build();
        this.validator = validator;
    }

    /** @param basePointer "/data" for action data, "" for a whole body */
    public <T> T read(JsonNode node, Class<T> type, String basePointer, String what) {
        if (node == null || !node.isObject()) {
            throw new InvalidPayloadException("The " + what + " is invalid.",
                    List.of(new FieldProblem(basePointer, "must be a JSON object")));
        }
        T value;
        try {
            value = strictMapper.treeToValue(node, type);
        } catch (JacksonException e) {
            throw new InvalidPayloadException("The " + what + " is invalid.",
                    List.of(new FieldProblem(pointerOf(basePointer, e), safeDetail(e))));
        }
        Set<ConstraintViolation<T>> violations = validator.validate(value);
        if (!violations.isEmpty()) {
            throw new InvalidPayloadException("The " + what + " is invalid.", violations.stream()
                    .map(v -> new FieldProblem(pointerOf(basePointer, v.getPropertyPath()), v.getMessage()))
                    .sorted(Comparator.comparing(FieldProblem::pointer))
                    .toList());
        }
        return value;
    }

    static String safeDetail(JacksonException e) {
        if (e instanceof UnrecognizedPropertyException u) {
            return "Unrecognized field \"" + u.getPropertyName() + "\"";
        }
        return "has the wrong type or format";
    }

    static String pointerOf(String base, JacksonException e) {
        StringBuilder sb = new StringBuilder(base);
        for (JacksonException.Reference ref : e.getPath()) {
            if (ref.getPropertyName() != null) {
                sb.append('/').append(escape(ref.getPropertyName()));
            } else if (ref.getIndex() >= 0) {
                sb.append('/').append(ref.getIndex());
            }
        }
        return sb.toString();
    }

    static String pointerOf(String base, Path path) {
        StringBuilder sb = new StringBuilder(base);
        for (Path.Node node : path) {
            if (node.getIndex() != null) {
                sb.append('/').append(node.getIndex());
            } else if (node.getKey() != null) {
                sb.append('/').append(escape(String.valueOf(node.getKey())));
            }
            if (node.getKind() != ElementKind.CONTAINER_ELEMENT && node.getName() != null) {
                sb.append('/').append(escape(node.getName()));
            }
        }
        return sb.toString();
    }

    private static String escape(String token) {
        return token.replace("~", "~0").replace("/", "~1");
    }
}
