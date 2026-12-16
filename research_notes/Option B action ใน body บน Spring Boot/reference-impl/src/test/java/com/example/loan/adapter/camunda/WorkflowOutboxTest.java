package com.example.loan.adapter.camunda;

import com.example.loan.application.Actor;
import com.example.loan.application.LoanApplicationService;
import com.example.loan.application.port.WorkflowPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.transaction.support.TransactionTemplate;
import com.example.loan.domain.ActionAccepted;
import com.example.loan.domain.ActionType;
import com.example.loan.domain.LoanStatus;
import java.util.Map;
import java.util.UUID;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

@SpringBootTest(properties = "camunda.client.enabled=false")
class WorkflowOutboxTest {

    static final Actor ALICE = new Actor("alice", Set.of("APPLICANT"));

    @Autowired LoanApplicationService service;
    @Autowired IncompleteEventPublications incomplete;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationEventPublisher events;
    @Autowired TransactionTemplate tx;
    @MockitoBean WorkflowPort workflow;

    @Test
    void outboxStoresEventsLongerThan255Characters() {
        // Without META-INF/orm.xml, Hibernate creates serialized_event as VARCHAR(255) and this commit fails.
        UUID appId = UUID.randomUUID();
        String reason = "x".repeat(2000);
        tx.executeWithoutResult(s -> events.publishEvent(new ActionAccepted(UUID.randomUUID(), appId,
                ActionType.CANCEL, LoanStatus.CANCELLED, Map.of("reason", reason))));
        verify(workflow, timeout(5000)).publishMessage(eq(WorkflowEventRelay.MSG_CANCELLED), eq(appId), any(), anyMap());
        Integer length = jdbc.queryForObject(
                "select max(length(serialized_event)) from event_publication where serialized_event like ?",
                Integer.class, "%" + appId + "%");
        assertThat(length).isGreaterThan(2000);
    }

    @Test
    void listenerRunsAfterCommitOnAnotherThreadWithoutEnableAsync() {
        AtomicReference<String> thread = new AtomicReference<>();
        doAnswer(inv -> { thread.set(Thread.currentThread().getName()); return null; })
                .when(workflow).startLoanProcess(any(), anyMap());
        service.open(ALICE);
        verify(workflow, timeout(5000)).startLoanProcess(any(), anyMap());
        System.out.println("EXB listener thread=" + thread.get() + " caller=" + Thread.currentThread().getName());
        assertThat(thread.get()).isNotEqualTo(Thread.currentThread().getName());
    }

    @Test
    void failedRelayStaysIncompleteAndIsResubmitted() throws Exception {
        doThrow(new IllegalStateException("camunda unavailable")).doNothing()
                .when(workflow).startLoanProcess(any(), anyMap());
        var view = service.open(ALICE);
        verify(workflow, timeout(5000).times(1)).startLoanProcess(any(), anyMap());
        String sql = "select count(*) from event_publication where completion_date is null and serialized_event like ?";
        Integer open = null;
        for (int i = 0; i < 50; i++) {
            open = jdbc.queryForObject(sql, Integer.class, "%" + view.id() + "%");
            String status = jdbc.queryForObject("select max(status) from event_publication where serialized_event like ?", String.class, "%" + view.id() + "%");
            if ("FAILED".equals(status)) { System.out.println("EXB after failure status=" + status + " incomplete=" + open); break; }
            Thread.sleep(100);
        }
        assertThat(open).isEqualTo(1);
        incomplete.resubmitIncompletePublicationsOlderThan(Duration.ZERO);
        verify(workflow, timeout(5000).times(2)).startLoanProcess(any(), anyMap());
        Integer after = null;
        for (int i = 0; i < 50 && (after == null || after > 0); i++) {
            Thread.sleep(100);
            after = jdbc.queryForObject(sql, Integer.class, "%" + view.id() + "%");
        }
        System.out.println("EXB after resubmit incomplete=" + after);
        assertThat(after).isZero();
    }
}
