package com.example.merchant.application;

import java.util.HashSet;
import java.util.Set;

/**
 * Parsed If-Match. ETags are strong and carry the JPA @Version, e.g. "3".
 * RFC 9110 If-Match uses strong comparison, so weak tags (W/"3") never match.
 */
public record VersionPrecondition(boolean any, Set<Long> versions) {

    public static VersionPrecondition parseIfMatch(String header) {
        String value = header.trim();
        if (value.equals("*")) {
            return new VersionPrecondition(true, Set.of());
        }
        Set<Long> versions = new HashSet<>();
        for (String raw : value.split(",")) {
            String tag = raw.trim();
            if (tag.length() >= 2 && tag.startsWith("\"") && tag.endsWith("\"")) {
                try {
                    versions.add(Long.parseLong(tag.substring(1, tag.length() - 1)));
                } catch (NumberFormatException ignored) {
                    // an ETag we never issued: cannot match
                }
            }
        }
        return new VersionPrecondition(false, Set.copyOf(versions));
    }

    public boolean matches(long currentVersion) {
        return any || versions.contains(currentVersion);
    }

    public static String etagOf(long version) {
        return "\"" + version + "\"";
    }
}
