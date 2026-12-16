package com.example.onboarding.domain;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Two requests acting on the same version: the second commit must fail instead of overwriting the first. */
@DataJpaTest(properties = "camunda.client.enabled=false")
@ActiveProfiles("test")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OptimisticLockingTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

    @Autowired
    OnboardingApplicationRepository repository;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Test
    void staleUpdateIsRejected() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        UUID id = tx.execute(s -> repository.save(OnboardingApplication.open("merchant-a", NOW)).getId());

        OnboardingApplication first = tx.execute(s -> repository.findById(id).orElseThrow());
        OnboardingApplication second = tx.execute(s -> repository.findById(id).orElseThrow());

        first.withdraw(NOW);
        tx.executeWithoutResult(s -> repository.saveAndFlush(first));

        second.provideBusinessInfo("Shop", "0105551234567", NOW);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> repository.saveAndFlush(second)))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);

        assertThat(repository.findById(id).orElseThrow().getStatus()).isEqualTo(ApplicationStatus.WITHDRAWN);
    }
}
