package com.example.claim.application;

import com.example.claim.domain.Claim;
import com.example.claim.domain.ClaimRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real threads against the real service and database. Not @Transactional on purpose. */
@SpringBootTest
class ConcurrencyTest {

    static final Actor CAROL = new Actor("carol", Set.of(Roles.CLAIMANT));
    static final Actor ADAM = new Actor("adam", Set.of(Roles.ADJUSTER));
    static final Actor BETH = new Actor("beth", Set.of(Roles.ADJUSTER));
    static final Set<String> LOSER_OUTCOMES = Set.of(
            "ObjectOptimisticLockingFailureException", "PreconditionFailedException", "replayed");

    @Autowired ClaimService service;
    @Autowired ClaimRepository repository;
    @Autowired RequestFingerprint fingerprint;
    @Autowired JsonMapper json;
    @Autowired TransactionTemplate tx;

    ActionCommand command(UUID id, Actor actor, long ifMatch, String key, String body) {
        JsonNode node = json.readTree(body);
        return new ActionCommand(id, node.get("action").asString(), node.get("data"),
                VersionPrecondition.parseIfMatch("\"" + ifMatch + "\""), key, fingerprint.of(node), actor);
    }

    static List<String> race(Callable<ClaimService.ActionResult> a, Callable<ClaimService.ActionResult> b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (Callable<ClaimService.ActionResult> c : List.of(a, b)) {
            futures.add(pool.submit(() -> {
                go.await();
                try {
                    return c.call().replayed() ? "replayed" : "ok";
                } catch (RuntimeException e) {
                    return e.getClass().getSimpleName();
                }
            }));
        }
        go.countDown();
        List<String> outcome = new ArrayList<>();
        for (Future<String> f : futures) outcome.add(f.get());
        pool.shutdown();
        return outcome;
    }

    /** A mobile double-tap: two identical requests (same key, same If-Match) at the same instant. */
    @Test
    void doubleSubmitAppliesOnce() throws Exception {
        String body = "{\"action\":\"SUBMIT_CLAIM\",\"data\":{\"policyNumber\":\"POL-1\",\"incidentDate\":\"2026-01-10\",\"amount\":500}}";
        for (int round = 0; round < 5; round++) {
            UUID id = service.open(CAROL).id();
            ActionCommand cmd = command(id, CAROL, 0, "double-tap-" + round, body);
            List<String> outcome = race(() -> service.execute(cmd), () -> service.execute(cmd));
            System.out.println("EXB double submit round " + round + " -> " + outcome);
            assertThat(outcome).containsOnlyOnce("ok");
            assertThat(outcome).allMatch(o -> o.equals("ok") || LOSER_OUTCOMES.contains(o));
            assertThat(repository.findById(id).orElseThrow().getVersion()).isEqualTo(1);
            // the client's next retry with the same key gets the stored response
            assertThat(service.execute(cmd).replayed()).isTrue();
        }
    }

    /** Two adjusters decide at the same time from the same version: exactly one decision wins. */
    @Test
    void twoAdjustersAtTheSameTimeOnlyOneWins() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID id = service.open(CAROL).id();
            service.execute(command(id, CAROL, 0, "submit-" + round,
                    "{\"action\":\"SUBMIT_CLAIM\",\"data\":{\"policyNumber\":\"POL-1\",\"incidentDate\":\"2026-01-10\",\"amount\":500}}"));
            service.execute(command(id, ADAM, 1, "review-" + round, "{\"action\":\"START_REVIEW\"}"));
            ActionCommand approve = command(id, ADAM, 2, "approve-" + round, "{\"action\":\"APPROVE\",\"data\":{\"approvedAmount\":500}}");
            ActionCommand reject = command(id, BETH, 2, "reject-" + round, "{\"action\":\"REJECT\",\"data\":{\"reason\":\"fraud suspected\"}}");
            List<String> outcome = race(() -> service.execute(approve), () -> service.execute(reject));
            System.out.println("EXB two adjusters round " + round + " -> " + outcome);
            assertThat(outcome).containsOnlyOnce("ok");
            assertThat(outcome).allMatch(o -> o.equals("ok") || LOSER_OUTCOMES.contains(o));
            Claim saved = repository.findById(id).orElseThrow();
            assertThat(saved.getVersion()).isEqualTo(3);
            assertThat(saved.getStatus().isTerminal()).isTrue();
        }
    }

    /** What @Version does underneath: UPDATE ... WHERE version = ? affects 0 rows -> exception (mapped to 412). */
    @Test
    void lostRaceAtFlushIsAnOptimisticLockFailure() {
        UUID id = repository.saveAndFlush(Claim.open(UUID.randomUUID(), "carol")).getId();
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            Claim mine = repository.findById(id).orElseThrow();
            Thread other = new Thread(() -> tx.executeWithoutResult(s -> repository.findById(id).orElseThrow()
                    .submit("POL-2", LocalDate.of(2026, 1, 1), BigDecimal.TEN, Instant.EPOCH)));
            other.start();
            try { other.join(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            mine.submit("POL-1", LocalDate.of(2026, 1, 1), BigDecimal.ONE, Instant.EPOCH);
            repository.saveAndFlush(mine);
        })).isInstanceOf(OptimisticLockingFailureException.class);
    }
}
