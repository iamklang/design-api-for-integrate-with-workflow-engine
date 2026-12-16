package com.example.loan.application;

import com.example.loan.application.port.WorkflowPort;
import com.example.loan.domain.LoanApplication;
import com.example.loan.domain.LoanApplicationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "camunda.client.enabled=false")
class OptimisticLockTest {

    @Autowired LoanApplicationRepository repository;
    @Autowired TransactionTemplate tx;
    @MockitoBean WorkflowPort workflow;

    @Test
    void lostRaceSurfacesAsObjectOptimisticLockingFailure() throws Exception {
        UUID id = repository.saveAndFlush(LoanApplication.open(UUID.randomUUID(), "alice")).getId();
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            LoanApplication mine = repository.findById(id).orElseThrow();      // reads version 0
            Thread other = new Thread(() -> tx.executeWithoutResult(s -> {
                LoanApplication theirs = repository.findById(id).orElseThrow();
                theirs.submitPersonalInfo("Other", LocalDate.of(1990, 1, 1));  // commits version 1
            }));
            other.start();
            try { other.join(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            mine.submitPersonalInfo("Mine", LocalDate.of(1990, 1, 1));
            repository.saveAndFlush(mine);                                      // UPDATE ... WHERE version = 0
        })).satisfies(e -> System.out.println("EXB lost race -> " + e.getClass().getName()))
          .isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
    }
}
