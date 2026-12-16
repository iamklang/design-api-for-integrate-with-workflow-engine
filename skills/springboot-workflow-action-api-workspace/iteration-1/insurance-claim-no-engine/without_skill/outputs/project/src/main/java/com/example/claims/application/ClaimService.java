package com.example.claims.application;

import com.example.claims.api.ApiException;
import com.example.claims.api.Caller;
import com.example.claims.api.ClaimActionRequest;
import com.example.claims.api.ClaimResponse;
import com.example.claims.api.ETags;
import com.example.claims.domain.Claim;
import com.example.claims.domain.ClaimAction;
import com.example.claims.domain.ClaimRepository;
import com.example.claims.domain.Role;
import com.example.claims.idempotency.IdempotencyRecord;
import com.example.claims.idempotency.IdempotencyService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class ClaimService {

    private final ClaimRepository claims;
    private final IdempotencyService idempotency;
    private final JsonMapper json;
    private final Clock clock;

    public ClaimService(ClaimRepository claims, IdempotencyService idempotency, JsonMapper json, Clock clock) {
        this.claims = claims;
        this.idempotency = idempotency;
        this.json = json;
        this.clock = clock;
    }

    public record Result(int status, ClaimResponse body, boolean replayed) {
    }

    @Transactional
    public Result createDraft(Caller caller, String idempotencyKey) {
        IdempotencyService.requireValidKey(idempotencyKey);
        if (caller.role() != Role.CLAIMANT) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ROLE_NOT_ALLOWED", "Only a CLAIMANT can create a claim");
        }
        String requestHash = IdempotencyService.hash("POST", "/claims", "");
        Optional<Result> replay = replay(caller, idempotencyKey, requestHash);
        if (replay.isPresent()) {
            return replay.get();
        }
        Claim claim = claims.saveAndFlush(Claim.newDraft(caller.userId(), clock.instant()));
        return remember(caller, idempotencyKey, requestHash, HttpStatus.CREATED, ClaimResponse.of(claim, caller.role()));
    }

    @Transactional(readOnly = true)
    public ClaimResponse get(Caller caller, UUID claimId) {
        return ClaimResponse.of(loadVisible(caller, claimId), caller.role());
    }

    /**
     * Order of checks: idempotent replay -> 404 -> 403 role -> 412 stale ETag -> 409 wrong state -> 422 business rule.
     * Everything (state change + idempotency record) commits in one transaction.
     */
    @Transactional
    public Result execute(Caller caller, UUID claimId, String ifMatch, String idempotencyKey, ClaimActionRequest request) {
        IdempotencyService.requireValidKey(idempotencyKey);
        String requestHash = IdempotencyService.hash("POST", "/claims/" + claimId + "/actions",
                json.writeValueAsString(request));
        Optional<Result> replay = replay(caller, idempotencyKey, requestHash);
        if (replay.isPresent()) {
            return replay.get();
        }

        long expectedVersion = ETags.parseIfMatch(ifMatch);
        Claim claim = loadVisible(caller, claimId);
        ClaimAction action = request.type();

        if (action.role() != caller.role()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ROLE_NOT_ALLOWED",
                    "Action " + action + " requires role " + action.role());
        }
        if (claim.getVersion() != expectedVersion) {
            throw new ApiException(HttpStatus.PRECONDITION_FAILED, "STALE_VERSION",
                    "Claim was modified by someone else; reload it and retry")
                    .with("currentVersion", claim.getVersion())
                    .with("currentStatus", claim.getStatus())
                    .header("ETag", ETags.of(claim.getVersion()));
        }
        if (!action.isAllowedFrom(claim.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "ACTION_NOT_ALLOWED",
                    "Action " + action + " is not allowed when claim is " + claim.getStatus())
                    .with("currentStatus", claim.getStatus())
                    .with("availableActions", ClaimAction.availableFor(claim.getStatus(), caller.role()));
        }

        Instant now = clock.instant();
        switch (request) {
            case ClaimActionRequest.SubmitClaim r -> claim.submit(r.policyNumber(), r.incidentDate(), r.amount(), now);
            case ClaimActionRequest.AddEvidence r -> claim.addEvidence(r.fileIds(), now);
            case ClaimActionRequest.StartReview r -> claim.startReview(caller.userId(), now);
            case ClaimActionRequest.Approve r -> claim.approve(r.approvedAmount(), caller.userId(), now);
            case ClaimActionRequest.Reject r -> claim.reject(r.reason(), caller.userId(), now);
        }
        // Flush now: Hibernate issues "UPDATE ... WHERE id=? AND version=?" and throws
        // ObjectOptimisticLockingFailureException if another transaction committed in between.
        claims.saveAndFlush(claim);

        return remember(caller, idempotencyKey, requestHash, HttpStatus.OK, ClaimResponse.of(claim, caller.role()));
    }

    private Claim loadVisible(Caller caller, UUID claimId) {
        return claims.findById(claimId)
                // A claimant must not learn that other people's claims exist: 404, not 403.
                .filter(c -> caller.role() == Role.ADJUSTER || c.getClaimantId().equals(caller.userId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CLAIM_NOT_FOUND", "Claim " + claimId + " not found"));
    }

    private Optional<Result> replay(Caller caller, String key, String requestHash) {
        return idempotency.findReplay(caller.userId(), key, requestHash)
                .map((IdempotencyRecord r) -> new Result(r.getResponseStatus(),
                        json.readValue(r.getResponseBody(), ClaimResponse.class), true));
    }

    private Result remember(Caller caller, String key, String requestHash, HttpStatus status, ClaimResponse body) {
        idempotency.store(caller.userId(), key, requestHash, status.value(), json.writeValueAsString(body));
        return new Result(status.value(), body, false);
    }
}
