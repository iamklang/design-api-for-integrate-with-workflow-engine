package com.example.debitcard.application;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The customer-facing documents (market conduct disclosure per card product, PDPA notice). Each version is
 * immutable; its SHA-256 is computed from the exact bytes served, so `documentDigest` proves what was shown.
 * Fails at startup if a configured document file is missing.
 */
@Component
public class DocumentCatalog {

    public record Document(String id, String version, String sha256, byte[] bytes) {
    }

    private final Map<String, Document> byKey = new HashMap<>();
    private final Map<String, Document> marketConductByProduct = new HashMap<>();
    private final Document pdpa;

    public DocumentCatalog(DebitCardProperties properties) {
        properties.documents().marketConduct().forEach((product, ref) -> marketConductByProduct.put(product, load(ref)));
        this.pdpa = load(properties.documents().pdpa());
    }

    private Document load(String ref) {
        String[] parts = ref.split("/", 2);
        ClassPathResource file = new ClassPathResource("documents/" + parts[0] + "/" + parts[1] + ".html");
        try {
            byte[] bytes = file.getContentAsByteArray();
            Document d = new Document(parts[0], parts[1], RequestFingerprint.sha256Hex(bytes), bytes);
            byKey.put(ref, d);
            return d;
        } catch (IOException e) {
            throw new UncheckedIOException("Missing document " + file.getPath(), e);
        }
    }

    public Document currentMarketConduct(String cardProductCode) {
        Document d = marketConductByProduct.get(cardProductCode);
        if (d == null) {
            throw new IllegalStateException("No market conduct document for " + cardProductCode);
        }
        return d;
    }

    public Document currentPdpa() {
        return pdpa;
    }

    public Optional<Document> find(String id, String version) {
        return Optional.ofNullable(byKey.get(id + "/" + version));
    }
}
