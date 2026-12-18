package com.example.debitcard.api;

import com.example.debitcard.application.DebitCardProperties;
import com.example.debitcard.application.StoredResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import java.net.URI;

/** Writes a StoredResponse (fresh or replayed) and adds the deprecation headers to every 2xx when enabled. */
@Component
class ResponseWriter {

    private final DebitCardProperties.Deprecation deprecation;

    ResponseWriter(DebitCardProperties properties) {
        this.deprecation = properties.deprecation();
    }

    ResponseEntity<String> write(StoredResponse r, boolean replayed) {
        ResponseEntity.BodyBuilder b = ResponseEntity.status(r.status())
                .contentType(MediaType.parseMediaType(r.contentType()));
        if (r.etag() != null) {
            b.eTag(r.etag());
        }
        if (r.location() != null) {
            b.location(URI.create(r.location()));
        }
        if (replayed) {
            b.header("Idempotent-Replayed", "true"); // vendor convention, not in the IETF draft
        }
        if (r.status() >= 200 && r.status() < 300) {
            b.headers(this::addDeprecation);
        }
        return b.body(r.body());
    }

    void addDeprecation(HttpHeaders h) {
        if (deprecation.enabled()) {
            h.set("Deprecation", deprecation.date());   // RFC 9745 §2
            h.set("Sunset", deprecation.sunset());      // RFC 8594 §3
            h.add(HttpHeaders.LINK, deprecation.link()); // RFC 9745 §3, rel="deprecation"
        }
    }
}
