package com.example.claims.api;

import com.example.claims.application.ClaimService;
import com.example.claims.domain.Role;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/claims")
public class ClaimController {

    static final String USER_ID = "X-User-Id";
    static final String USER_ROLE = "X-User-Role";
    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String REPLAYED = "Idempotent-Replayed";

    private final ClaimService service;

    public ClaimController(ClaimService service) {
        this.service = service;
    }

    /** Create an empty DRAFT. Idempotent so a retried tap does not create two drafts. */
    @PostMapping
    public ResponseEntity<ClaimResponse> create(
            @RequestHeader(USER_ID) String userId,
            @RequestHeader(USER_ROLE) Role role,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        ClaimService.Result result = service.createDraft(new Caller(userId, role), idempotencyKey);
        return ResponseEntity.status(result.status())
                .location(URI.create("/claims/" + result.body().id()))
                .eTag(result.body().etag())
                .header(REPLAYED, String.valueOf(result.replayed()))
                .body(result.body());
    }

    @GetMapping("/{claimId}")
    public ResponseEntity<ClaimResponse> get(
            @RequestHeader(USER_ID) String userId,
            @RequestHeader(USER_ROLE) Role role,
            @PathVariable UUID claimId) {
        ClaimResponse body = service.get(new Caller(userId, role), claimId);
        return ResponseEntity.ok().eTag(body.etag()).body(body);
    }

    /**
     * Single command endpoint: {"action": "SUBMIT_CLAIM", ...}.
     * Requires If-Match (lost-update guard) and Idempotency-Key (retry guard).
     */
    @PostMapping("/{claimId}/actions")
    public ResponseEntity<ClaimResponse> act(
            @RequestHeader(USER_ID) String userId,
            @RequestHeader(USER_ROLE) Role role,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @PathVariable UUID claimId,
            @Valid @RequestBody ClaimActionRequest request) {
        ClaimService.Result result = service.execute(new Caller(userId, role), claimId, ifMatch, idempotencyKey, request);
        return ResponseEntity.status(result.status())
                .eTag(result.body().etag())
                .header(REPLAYED, String.valueOf(result.replayed()))
                .body(result.body());
    }
}
