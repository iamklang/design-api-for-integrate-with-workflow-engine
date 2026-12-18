package com.example.debitcard.application;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Spec: SHA-256 of the whole body with object keys sorted (draft §2.4), so key order does not matter. */
@Component
public class RequestFingerprint {

    private final JsonMapper canonical;

    public RequestFingerprint(JsonMapper jsonMapper) {
        this.canonical = jsonMapper.rebuild().enable(JsonNodeFeature.WRITE_PROPERTIES_SORTED).build();
    }

    public String of(JsonNode body) {
        return sha256Hex(canonical.writeValueAsBytes(body));
    }

    public static String ofText(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
