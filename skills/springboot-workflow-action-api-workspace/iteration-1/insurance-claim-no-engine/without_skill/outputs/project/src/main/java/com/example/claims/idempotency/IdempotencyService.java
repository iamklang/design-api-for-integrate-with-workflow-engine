package com.example.claims.idempotency;

import com.example.claims.api.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Must be called inside the caller's transaction (MANDATORY) so that the
 * stored response commits or rolls back together with the state change.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class IdempotencyService {

    /** Keys older than this are treated as unknown (a scheduled job should also purge them). */
    public static final Duration RETENTION = Duration.ofHours(24);

    private static final Pattern KEY_FORMAT = Pattern.compile("[A-Za-z0-9_\\-:.]{8,100}");

    private final IdempotencyRecordRepository repository;
    private final Clock clock;

    public IdempotencyService(IdempotencyRecordRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public static void requireValidKey(String key) {
        if (key == null || key.isBlank()) {
            throw new ApiException(HttpStatus.PRECONDITION_REQUIRED, "IDEMPOTENCY_KEY_REQUIRED",
                    "Header Idempotency-Key is required for state-changing requests");
        }
        if (!KEY_FORMAT.matcher(key).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_INVALID",
                    "Idempotency-Key must be 8-100 chars of [A-Za-z0-9_-:.] (a UUID is recommended)");
        }
    }

    /** Returns the stored response if this exact request was already processed. */
    public Optional<IdempotencyRecord> findReplay(String userId, String key, String requestHash) {
        Optional<IdempotencyRecord> found = repository.findByUserIdAndIdempotencyKey(userId, key);
        if (found.isPresent() && found.get().getCreatedAt().isBefore(clock.instant().minus(RETENTION))) {
            repository.delete(found.get()); // expired: the key may be used again
            repository.flush();
            return Optional.empty();
        }
        return found.map(r -> {
                    if (!r.getRequestHash().equals(requestHash)) {
                        throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "IDEMPOTENCY_KEY_REUSED",
                                "Idempotency-Key was already used for a different request");
                    }
                    return r;
                });
    }

    public void store(String userId, String key, String requestHash, int status, String body) {
        try {
            repository.saveAndFlush(new IdempotencyRecord(userId, key, requestHash, status, body, clock.instant()));
        } catch (DataIntegrityViolationException e) {
            // Same key is being processed concurrently by another request; this transaction rolls back.
            throw new ApiException(HttpStatus.CONFLICT, "REQUEST_IN_PROGRESS",
                    "A request with the same Idempotency-Key is being processed; retry shortly");
        }
    }

    public static String hash(String method, String path, String body) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((method + " " + path + "\n" + (body == null ? "" : body))
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
