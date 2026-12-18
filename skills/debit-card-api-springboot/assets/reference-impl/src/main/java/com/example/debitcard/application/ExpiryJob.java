package com.example.debitcard.application;

import com.example.debitcard.domain.DebitCardApplicationRepository;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Moves non-final applications to EXPIRED at `expiresAt` (spec "No application is left half-way").
 * With Camunda this is a timer boundary event on the waiting task instead; reads also expire lazily.
 */
@Component
public class ExpiryJob {

    private final DebitCardApplicationRepository repository;
    private final DebitCardApplicationService service;
    private final Clock clock;

    public ExpiryJob(DebitCardApplicationRepository repository, DebitCardApplicationService service, Clock clock) {
        this.repository = repository;
        this.service = service;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${debitcard.expiry-sweep-interval:PT1M}")
    public int sweep() {
        int expired = 0;
        for (var id : repository.findDueForExpiry(clock.instant())) {
            try {
                service.expireIfDue(id);
                expired++;
            } catch (OptimisticLockingFailureException e) {
                // another node or a request changed it at the same moment; the next sweep or read will see it
            }
        }
        return expired;
    }
}
