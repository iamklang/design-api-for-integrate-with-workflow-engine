package com.example.debitcard.application;

import com.example.debitcard.application.InvalidPayloadException.FieldProblem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Set;

/**
 * First phase of Option B: only `{action, data}` is read here. The envelope is strict like `data`
 * (spec `ActionRequest` members have `additionalProperties: false`). A missing `data` counts as `{}`.
 */
public record ActionEnvelope(String action, JsonNode data) {

    private static final Set<String> MEMBERS = Set.of("action", "data");

    public static ActionEnvelope read(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw new InvalidPayloadException("The request body must be a JSON object.",
                    List.of(new FieldProblem("", "must be a JSON object")));
        }
        JsonNode action = body.get("action");
        if (action == null || !action.isString()) {
            throw new InvalidPayloadException("The request has no action.",
                    List.of(new FieldProblem("/action", "must be a string naming the action")));
        }
        JsonNode data = body.get("data");
        if (data == null || data.isNull()) {
            data = JsonNodeFactory.instance.objectNode();
        }
        return new ActionEnvelope(action.asString(), data);
    }

    /** Envelope members other than action and data; checked after the action is known. */
    public static List<FieldProblem> unknownMembers(JsonNode body) {
        return body.propertyNames().stream()
                .filter(n -> !MEMBERS.contains(n))
                .map(n -> new FieldProblem("/" + n.replace("~", "~0").replace("/", "~1"), "Unrecognized field \"" + n + "\""))
                .toList();
    }

    /** The body as it is fingerprinted: `data` always present, so `{action}` and `{action, data: {}}` are one request. */
    public ObjectNode normalized() {
        ObjectNode n = JsonNodeFactory.instance.objectNode();
        n.put("action", action);
        n.set("data", data);
        return n;
    }
}
