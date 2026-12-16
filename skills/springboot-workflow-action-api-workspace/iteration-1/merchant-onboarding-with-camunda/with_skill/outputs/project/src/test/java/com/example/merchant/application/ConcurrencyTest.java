package com.example.merchant.application;

import com.example.merchant.application.port.WorkflowPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "camunda.client.enabled=false")
class ConcurrencyTest {

    static final Actor MERCHANT = new Actor("race-merchant", Set.of("MERCHANT"));

    @Autowired MerchantOnboardingService service;
    @Autowired RequestFingerprint fingerprint;
    @Autowired JsonMapper json;
    @MockitoBean WorkflowPort workflow;

    /** Exactly one wins; the loser fails on @Version (-> 412) or replays, never a second state change. */
    @Test
    void twoConcurrentRequestsWithSameKeyAndSameIfMatch() throws Exception {
        for (int round = 0; round < 5; round++) {
            MerchantOnboardingView view = service.open(MERCHANT);
            ActionCommand cmd = OnboardingFixtures.command(json, fingerprint, view.id(), 0,
                    OnboardingFixtures.BUSINESS, "same-key-" + round + "-abc", MERCHANT);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    try {
                        return service.execute(cmd).replayed() ? "replayed" : "ok";
                    } catch (RuntimeException e) {
                        return e.getClass().getSimpleName();
                    }
                }));
            }
            go.countDown();
            List<String> outcome = new ArrayList<>();
            for (Future<String> f : results) outcome.add(f.get());
            pool.shutdown();
            assertThat(outcome).containsOnlyOnce("ok");
            assertThat(service.get(view.id(), MERCHANT).version()).isEqualTo(1);
        }
    }
}
