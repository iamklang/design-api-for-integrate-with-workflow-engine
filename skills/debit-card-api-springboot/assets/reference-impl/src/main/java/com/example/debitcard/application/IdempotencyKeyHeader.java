package com.example.debitcard.application;

import java.util.regex.Pattern;

/**
 * The Idempotency-Key is a Structured Field String (RFC 9651), so it arrives in double quotes.
 * Inside: 8-128 characters from A-Z a-z 0-9 _ - : . (spec). Returns the unquoted key.
 */
public final class IdempotencyKeyHeader {

    private static final Pattern QUOTED = Pattern.compile("^\"([A-Za-z0-9_\\-:.]{8,128})\"$");

    private IdempotencyKeyHeader() {
    }

    public static String parse(String header) {
        if (header == null || header.isBlank()) {
            throw new IdempotencyKeyMissingException();
        }
        var m = QUOTED.matcher(header.trim());
        if (!m.matches()) {
            throw new InvalidIdempotencyKeyException();
        }
        return m.group(1);
    }
}
