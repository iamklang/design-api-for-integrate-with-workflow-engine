package com.example.merchant.application;

import com.example.merchant.application.InvalidPayloadException.FieldProblem;
import com.example.merchant.application.command.ActionData;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Second phase of Option B: bind "data" to the type the action expects, then run Bean Validation.
 * Uses a strict copy of the Boot-configured mapper so a field that belongs to another action is rejected
 * instead of silently ignored (Jackson 3 has FAIL_ON_UNKNOWN_PROPERTIES disabled by default).
 */
@Component
public class ActionPayloadReader {

    private final JsonMapper strictMapper;
    private final Validator validator;

    public ActionPayloadReader(JsonMapper jsonMapper, Validator validator) {
        this.strictMapper = jsonMapper.rebuild()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .build();
        this.validator = validator;
    }

    public <D extends ActionData> D read(JsonNode data, Class<D> type) {
        if (data == null || data.isNull() || data.isMissingNode()) {
            data = strictMapper.createObjectNode();
        }
        if (!data.isObject()) {
            throw new InvalidPayloadException(List.of(new FieldProblem("/data", "must be a JSON object")));
        }
        D value;
        try {
            value = strictMapper.treeToValue(data, type);
        } catch (JacksonException e) {
            throw new InvalidPayloadException(List.of(new FieldProblem(pointerOf(e), e.getOriginalMessage())));
        }
        Set<ConstraintViolation<D>> violations = validator.validate(value);
        if (!violations.isEmpty()) {
            throw new InvalidPayloadException(violations.stream()
                    .map(v -> new FieldProblem(pointerOf(v.getPropertyPath()), v.getMessage()))
                    .sorted(Comparator.comparing(FieldProblem::pointer))
                    .toList());
        }
        return value;
    }

    static String pointerOf(JacksonException e) {
        StringBuilder sb = new StringBuilder("/data");
        for (JacksonException.Reference ref : e.getPath()) {
            if (ref.getPropertyName() != null) {
                sb.append('/').append(escape(ref.getPropertyName()));
            } else if (ref.getIndex() >= 0) {
                sb.append('/').append(ref.getIndex());
            }
        }
        return sb.toString();
    }

    static String pointerOf(Path path) {
        StringBuilder sb = new StringBuilder("/data");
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
