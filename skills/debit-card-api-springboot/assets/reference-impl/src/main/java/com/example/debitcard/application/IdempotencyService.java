package com.example.debitcard.application;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Idempotency-Key (draft-ietf-httpapi-idempotency-key-header-09).
 * begin() commits an IN_PROGRESS row in its own transaction before any work, so a duplicate that arrives
 * while the first call is still running sees it and gets 409. The success response is stored in the SAME
 * transaction as the state change (completeInCurrentTransaction); a final 4xx is stored on its own; a 503
 * or an unexpected error deletes the row, so a retry with the same key runs again.
 */
@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository repository;
    private final TransactionTemplate requiresNew;
    private final Clock clock;
    private final DebitCardProperties.Idempotency config;

    public IdempotencyService(IdempotencyRecordRepository repository, PlatformTransactionManager tm, Clock clock,
                              DebitCardProperties properties) {
        this.repository = repository;
        this.requiresNew = new TransactionTemplate(tm);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
        this.config = properties.idempotency();
    }

    /** Empty: go ahead (the row is now IN_PROGRESS). Present: replay this stored response. */
    public Optional<StoredResponse> begin(String scopeKey, String requestHash) {
        try {
            return requiresNew.execute(tx -> beginInTransaction(scopeKey, requestHash));
        } catch (DataIntegrityViolationException raced) {
            // another request inserted the same scope key between our find and our insert
            return requiresNew.execute(tx -> beginInTransaction(scopeKey, requestHash));
        }
    }

    private Optional<StoredResponse> beginInTransaction(String scopeKey, String requestHash) {
        Instant now = clock.instant();
        Optional<IdempotencyRecord> found = repository.findById(scopeKey);
        if (found.isEmpty()) {
            repository.saveAndFlush(new IdempotencyRecord(scopeKey, requestHash, now));
            return Optional.empty();
        }
        IdempotencyRecord rec = found.get();
        if (!rec.getCreatedAt().plus(config.retention()).isAfter(now)) {
            rec.restart(requestHash, now); // older than 24 h: the key is new again (draft §2.3)
            return Optional.empty();
        }
        if (!rec.getRequestHash().equals(requestHash)) {
            throw new IdempotencyKeyReusedException();
        }
        if (rec.getState() == IdempotencyRecord.State.COMPLETED) {
            return Optional.of(rec.response());
        }
        if (rec.getUpdatedAt().plus(config.inProgressTimeout()).isBefore(now)) {
            rec.restart(requestHash, now); // the first attempt died without finishing: take over
            return Optional.empty();
        }
        throw new RequestInProgressException();
    }

    /** Call inside the transaction that changes the application, so both commit or neither does. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void completeInCurrentTransaction(String scopeKey, StoredResponse response) {
        repository.findById(scopeKey).ifPresent(rec -> rec.complete(response, clock.instant()));
    }

    /** Store a final 4xx outcome (no state change happened). */
    public void complete(String scopeKey, StoredResponse response) {
        requiresNew.executeWithoutResult(tx ->
                repository.findById(scopeKey).ifPresent(rec -> rec.complete(response, clock.instant())));
    }

    /** 503 or unexpected failure: forget the key so a retry runs again. */
    public void abandon(String scopeKey) {
        requiresNew.executeWithoutResult(tx -> repository.deleteById(scopeKey));
    }

    @Scheduled(fixedDelayString = "${debitcard.idempotency.purge-interval:PT1H}")
    public void purgeExpired() {
        requiresNew.executeWithoutResult(tx -> repository.deleteCreatedBefore(clock.instant().minus(config.retention())));
    }
}
