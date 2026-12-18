package com.example.debitcard.application;

import java.util.HashSet;
import java.util.Set;

/**
 * Parsed If-Match (RFC 9110 §13.1.1). ETags are strong and carry the JPA @Version, e.g. "3".
 * Strong comparison: a weak tag W/"3" never matches. `*` matches any existing application.
 */
public record IfMatch(boolean any, Set<Long> versions) {

    public static IfMatch parse(String header) {
        if (header == null || header.isBlank()) {
            throw new PreconditionRequiredException();
        }
        String value = header.trim();
        if (value.equals("*")) {
            return new IfMatch(true, Set.of());
        }
        Set<Long> versions = new HashSet<>();
        for (String raw : value.split(",")) {
            String tag = raw.trim();
            if (tag.length() >= 2 && tag.startsWith("\"") && tag.endsWith("\"")) {
                try {
                    versions.add(Long.parseLong(tag.substring(1, tag.length() - 1)));
                } catch (NumberFormatException ignored) {
                    // a tag we never issued cannot match
                }
            }
        }
        return new IfMatch(false, Set.copyOf(versions));
    }

    public boolean matches(long currentVersion) {
        return any || versions.contains(currentVersion);
    }

    public static String etagOf(long version) {
        return "\"" + version + "\"";
    }
}
