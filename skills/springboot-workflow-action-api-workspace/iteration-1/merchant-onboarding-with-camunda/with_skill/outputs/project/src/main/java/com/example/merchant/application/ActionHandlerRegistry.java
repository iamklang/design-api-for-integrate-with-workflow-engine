package com.example.merchant.application;

import com.example.merchant.domain.ActionType;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

@Component
public class ActionHandlerRegistry {

    private final Map<ActionType, ActionHandler<?>> handlers = new EnumMap<>(ActionType.class);

    public ActionHandlerRegistry(List<ActionHandler<?>> all) {
        for (ActionHandler<?> h : all) {
            ActionHandler<?> previous = handlers.put(h.action(), h);
            if (previous != null) {
                throw new IllegalStateException("Two handlers for " + h.action() + ": "
                        + previous.getClass().getName() + ", " + h.getClass().getName());
            }
        }
        List<ActionType> missing = Arrays.stream(ActionType.values()).filter(a -> !handlers.containsKey(a)).toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("No handler for actions " + missing);
        }
    }

    public ActionHandler<?> resolve(String actionName) {
        ActionType type;
        try {
            type = ActionType.valueOf(actionName);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new UnknownActionException(actionName, supportedActions());
        }
        return handlers.get(type);
    }

    public ActionHandler<?> get(ActionType type) {
        return handlers.get(type);
    }

    public Set<String> supportedActions() {
        Set<String> names = new TreeSet<>();
        handlers.keySet().forEach(a -> names.add(a.name()));
        return names;
    }
}
