package com.example.merchant.application;

import com.example.merchant.application.port.WorkflowPort;
import com.example.merchant.domain.MerchantOnboarding;
import com.example.merchant.domain.MerchantOnboardingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "camunda.client.enabled=false")
class OptimisticLockTest {

    @Autowired MerchantOnboardingRepository repository;
    @Autowired TransactionTemplate tx;
    @MockitoBean WorkflowPort workflow;

    @Test
    void lostRaceSurfacesAsOptimisticLockingFailure() {
        UUID id = repository.saveAndFlush(MerchantOnboarding.open(UUID.randomUUID(), "somchai")).getId();
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            MerchantOnboarding mine = repository.findById(id).orElseThrow();      // reads version 0
            Thread other = new Thread(() -> tx.executeWithoutResult(s -> {
                MerchantOnboarding theirs = repository.findById(id).orElseThrow();
                theirs.submitBusinessInfo("Other", "0105556000002");              // commits version 1
            }));
            other.start();
            try { other.join(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            mine.submitBusinessInfo("Mine", "0105556000001");
            repository.saveAndFlush(mine);                                        // UPDATE ... WHERE version = 0
        })).isInstanceOf(OptimisticLockingFailureException.class);
    }
}
