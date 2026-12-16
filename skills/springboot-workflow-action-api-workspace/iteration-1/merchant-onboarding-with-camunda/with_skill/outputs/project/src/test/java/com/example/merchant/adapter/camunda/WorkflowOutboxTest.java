package com.example.merchant.adapter.camunda;

import com.example.merchant.application.Actor;
import com.example.merchant.application.MerchantOnboardingService;
import com.example.merchant.application.MerchantOnboardingView;
import com.example.merchant.application.RequestFingerprint;
import com.example.merchant.application.port.WorkflowPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.merchant.application.OnboardingFixtures.SUBMIT;
import static com.example.merchant.application.OnboardingFixtures.readyToSubmit;
import static com.example.merchant.application.OnboardingFixtures.run;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/** Not @Transactional on purpose: after-commit listeners never fire in a rolled-back test transaction. */
@SpringBootTest(properties = "camunda.client.enabled=false")
class WorkflowOutboxTest {

    static final Actor MERCHANT = new Actor("outbox-merchant", Set.of("MERCHANT"));

    @Autowired MerchantOnboardingService service;
    @Autowired RequestFingerprint fingerprint;
    @Autowired JsonMapper json;
    @Autowired IncompleteEventPublications incomplete;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean WorkflowPort workflow;

    @Test
    void submitIsRelayedAfterCommitOnAnotherThread() {
        AtomicReference<String> thread = new AtomicReference<>();
        MerchantOnboardingView ready = readyToSubmit(service, json, fingerprint, MERCHANT);
        doAnswer(inv -> { thread.set(Thread.currentThread().getName()); return null; })
                .when(workflow).startOnboardingProcess(eq(ready.id()), anyMap());
        run(service, json, fingerprint, ready, SUBMIT, MERCHANT);
        verify(workflow, timeout(5000)).startOnboardingProcess(eq(ready.id()), anyMap());
        assertThat(thread.get()).isNotNull().isNotEqualTo(Thread.currentThread().getName());
    }

    @Test
    void failedRelayStaysIncompleteAndIsResubmitted() throws Exception {
        MerchantOnboardingView ready = readyToSubmit(service, json, fingerprint, MERCHANT);
        doThrow(new IllegalStateException("camunda unavailable")).doNothing()
                .when(workflow).startOnboardingProcess(eq(ready.id()), anyMap());
        run(service, json, fingerprint, ready, SUBMIT, MERCHANT);
        verify(workflow, timeout(5000).times(1)).startOnboardingProcess(eq(ready.id()), anyMap());

        String incompleteSql = "select count(*) from event_publication where completion_date is null and serialized_event like ?";
        String like = "%" + ready.id() + "%SUBMIT\"%";
        Integer open = waitFor(() -> jdbc.queryForObject(incompleteSql, Integer.class, like), 1);
        assertThat(open).isEqualTo(1);

        incomplete.resubmitIncompletePublicationsOlderThan(Duration.ZERO);
        verify(workflow, timeout(5000).times(2)).startOnboardingProcess(eq(ready.id()), anyMap());
        Integer after = waitFor(() -> jdbc.queryForObject(incompleteSql, Integer.class, like), 0);
        assertThat(after).isZero();
    }

    private static Integer waitFor(java.util.function.Supplier<Integer> query, int expected) throws InterruptedException {
        Integer value = null;
        for (int i = 0; i < 50; i++) {
            value = query.get();
            if (value != null && value == expected) {
                break;
            }
            Thread.sleep(100);
        }
        return value;
    }
}
