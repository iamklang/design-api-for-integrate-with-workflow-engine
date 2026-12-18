package com.example.debitcard.api;

import com.example.debitcard.application.DocumentCatalog;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Base64;
import java.util.HexFormat;

/**
 * GET /documents/{id}/{version}: the exact bytes the customer must read. A version never changes, so it is
 * cacheable for a year (RFC 9111 §5.2.2.1, §5.2.2.9; RFC 8246 immutable) and carries Repr-Digest (RFC 9530 §3).
 */
@RestController
class DocumentController {

    private final DocumentCatalog catalog;
    private final ResponseWriter writer;

    DocumentController(DocumentCatalog catalog, ResponseWriter writer) {
        this.catalog = catalog;
        this.writer = writer;
    }

    @GetMapping("/documents/{documentId}/{documentVersion}")
    ResponseEntity<byte[]> get(@PathVariable String documentId, @PathVariable String documentVersion) {
        DocumentCatalog.Document d = catalog.find(documentId, documentVersion)
                .orElseThrow(DocumentNotFoundException::new);
        String b64 = Base64.getEncoder().encodeToString(HexFormat.of().parseHex(d.sha256()));
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, java.nio.charset.StandardCharsets.UTF_8))
                .eTag("\"" + d.sha256() + "\"")
                .header("Repr-Digest", "sha-256=:" + b64 + ":")
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=31536000, immutable")
                .headers(writer::addDeprecation)
                .body(d.bytes());
    }

    static class DocumentNotFoundException extends RuntimeException {
        DocumentNotFoundException() {
            super("No such document version.");
        }
    }

}
