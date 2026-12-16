package com.example.loan.application;

import com.example.loan.application.port.WorkflowPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "camunda.client.enabled=false")
class ConcurrencyAndSecurityTest {

    static final Actor ALICE = new Actor("alice", Set.of("APPLICANT"));

    @Autowired LoanApplicationService service;
    @Autowired RequestFingerprint fingerprint;
    @Autowired JsonMapper json;
    @Autowired FilterChainProxy filterChainProxy;
    @MockitoBean WorkflowPort workflow;

    @Test
    void twoConcurrentRequestsWithSameKeyAndSameIfMatch() throws Exception {
        for (int round = 0; round < 5; round++) {
            var view = service.open(ALICE);
            String body = "{\"action\":\"SUBMIT_PERSONAL_INFO\",\"data\":{\"fullName\":\"Alice\",\"birthDate\":\"1990-04-01\"}}";
            var node = json.readTree(body);
            ActionCommand cmd = new ActionCommand(view.id(), "SUBMIT_PERSONAL_INFO", node.get("data"),
                    VersionPrecondition.parseIfMatch("\"0\""), "same-key-123", fingerprint.of(node), ALICE);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    try {
                        var r = service.execute(cmd);
                        return r.replayed() ? "replayed" : "ok";
                    } catch (RuntimeException e) {
                        return e.getClass().getSimpleName();
                    }
                }));
            }
            go.countDown();
            List<String> outcome = new ArrayList<>();
            for (Future<String> f : results) outcome.add(f.get());
            pool.shutdown();
            System.out.println("EXB concurrent same key round " + round + " -> " + outcome);
            assertThat(outcome).contains("ok");
        }
    }

    @Test
    void whichRequestMatcherDoesSecurity7Build() throws Exception {
        for (var chain : filterChainProxy.getFilterChains()) {
            for (var filter : chain.getFilters()) {
                if (filter instanceof AuthorizationFilter af) {
                    Object manager = af.getAuthorizationManager();
                    Field f = manager.getClass().getDeclaredField("mappings");
                    f.setAccessible(true);
                    for (Object mapping : (List<?>) f.get(manager)) {
                        Object matcher = mapping.getClass().getMethod("getRequestMatcher").invoke(mapping);
                        System.out.println("EXB matcher " + matcher.getClass().getName() + " " + matcher);
                    }
                }
            }
        }
    }
}
