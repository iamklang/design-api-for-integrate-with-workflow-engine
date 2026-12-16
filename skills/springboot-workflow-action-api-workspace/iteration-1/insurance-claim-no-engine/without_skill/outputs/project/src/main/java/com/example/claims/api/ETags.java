package com.example.claims.api;

import org.springframework.http.HttpStatus;

/** Strong ETag derived from the JPA @Version: "3". */
public final class ETags {

    private ETags() {
    }

    public static String of(long version) {
        return "\"" + version + "\"";
    }

    public static long parseIfMatch(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new ApiException(HttpStatus.PRECONDITION_REQUIRED, "IF_MATCH_REQUIRED",
                    "Header If-Match with the claim ETag is required to change a claim");
        }
        String value = ifMatch.trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IF_MATCH_INVALID",
                    "If-Match must be the ETag returned by the server, e.g. \"3\"");
        }
    }
}
