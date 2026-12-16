package com.example.claims.api;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end through HTTP + real transactions (no @Transactional on the test,
 * so concurrency tests see real commits).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ClaimApiIntegrationTest {

    private static final String CLAIMANT = "claimant-1";
    private static final String ADJUSTER_A = "adjuster-a";
    private static final String ADJUSTER_B = "adjuster-b";

    @Autowired
    MockMvc mvc;

    // ---------------------------------------------------------------- happy paths

    @Test
    void fullApprovePath_exposesAvailableActionsAtEveryStep() throws Exception {
        MvcResult created = mvc.perform(asClaimant(post("/claims")).header("Idempotency-Key", key()))
                .andExpect(status().isCreated())
                .andExpect(header().string("ETag", "\"0\""))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.availableActions", containsInAnyOrder("SUBMIT_CLAIM", "ADD_EVIDENCE")))
                .andReturn();
        String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");

        String etag = act(asClaimant(post(actions(id))), "\"0\"", key(),
                """
                {"action":"ADD_EVIDENCE","fileIds":["file-1","file-2"]}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.evidenceFileIds", containsInAnyOrder("file-1", "file-2")))
                .andReturn().getResponse().getHeader("ETag");

        etag = act(asClaimant(post(actions(id))), etag, key(), submitBody("15000.50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.availableActions", containsInAnyOrder("ADD_EVIDENCE")))
                .andReturn().getResponse().getHeader("ETag");

        // the same claim seen by an adjuster offers adjuster actions
        mvc.perform(asAdjuster(get("/claims/" + id), ADJUSTER_A))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", etag))
                .andExpect(jsonPath("$.availableActions", containsInAnyOrder("START_REVIEW")));

        etag = act(asAdjuster(post(actions(id)), ADJUSTER_A), etag, key(), "{\"action\":\"START_REVIEW\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNDER_REVIEW"))
                .andExpect(jsonPath("$.availableActions", containsInAnyOrder("APPROVE", "REJECT")))
                .andReturn().getResponse().getHeader("ETag");

        act(asAdjuster(post(actions(id)), ADJUSTER_A), etag, key(), "{\"action\":\"APPROVE\",\"approvedAmount\":15000.50}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.approvedAmount").value(15000.50))
                .andExpect(jsonPath("$.reviewerId").value(ADJUSTER_A))
                .andExpect(jsonPath("$.availableActions", empty()));
    }

    @Test
    void rejectPath() throws Exception {
        String id = underReviewClaim("500");

        act(asAdjuster(post(actions(id)), ADJUSTER_A), etagOf(id), key(), "{\"action\":\"REJECT\",\"reason\":\"Policy lapsed\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectReason").value("Policy lapsed"))
                .andExpect(jsonPath("$.availableActions", empty()));
    }

    // ---------------------------------------------------------------- validation & rules

    @Test
    void submitValidation_incidentDateMustBeInThePast_amountPositive() throws Exception {
        String id = draft();

        act(asClaimant(post(actions(id))), "\"0\"", key(), """
                {"action":"SUBMIT_CLAIM","policyNumber":"POL-1","incidentDate":"%s","amount":100}
                """.formatted(LocalDate.now()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("incidentDate"));

        act(asClaimant(post(actions(id))), "\"0\"", key(), """
                {"action":"SUBMIT_CLAIM","policyNumber":"POL-1","incidentDate":"%s","amount":0}
                """.formatted(LocalDate.now().minusDays(1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("amount"));

        act(asClaimant(post(actions(id))), "\"0\"", key(), """
                {"action":"SUBMIT_CLAIM","incidentDate":"%s","amount":10}
                """.formatted(LocalDate.now().minusDays(1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("policyNumber"));
    }

    @Test
    void unknownActionIsBadRequest() throws Exception {
        act(asClaimant(post(actions(draft()))), "\"0\"", key(), "{\"action\":\"DELETE_EVERYTHING\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void addEvidenceRequiresFileIds() throws Exception {
        act(asClaimant(post(actions(draft()))), "\"0\"", key(), "{\"action\":\"ADD_EVIDENCE\",\"fileIds\":[]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("fileIds"));
    }

    @Test
    void approvedAmountCannotExceedClaimedAmount() throws Exception {
        String id = underReviewClaim("1000.00");

        act(asAdjuster(post(actions(id)), ADJUSTER_A), etagOf(id), key(), "{\"action\":\"APPROVE\",\"approvedAmount\":1000.01}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("APPROVED_AMOUNT_EXCEEDS_CLAIMED"));

        mvc.perform(asAdjuster(get("/claims/" + id), ADJUSTER_A)).andExpect(jsonPath("$.status").value("UNDER_REVIEW"));
    }

    @Test
    void rejectRequiresReason() throws Exception {
        String id = underReviewClaim("10");
        act(asAdjuster(post(actions(id)), ADJUSTER_A), etagOf(id), key(), "{\"action\":\"REJECT\",\"reason\":\"  \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
    }

    // ---------------------------------------------------------------- roles & state guard

    @Test
    void wrongRoleIsForbidden() throws Exception {
        String id = submittedClaim("100");

        act(asClaimant(post(actions(id))), etagOf(id), key(), "{\"action\":\"START_REVIEW\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROLE_NOT_ALLOWED"));

        act(asAdjuster(post(actions(id)), ADJUSTER_A), etagOf(id), key(), submitBody("100"))
                .andExpect(status().isForbidden());

        mvc.perform(asAdjuster(post("/claims"), ADJUSTER_A).header("Idempotency-Key", key()))
                .andExpect(status().isForbidden());
    }

    @Test
    void actionInWrongStatusIsConflictAndTellsClientWhatIsAllowed() throws Exception {
        String id = underReviewClaim("100");

        act(asClaimant(post(actions(id))), etagOf(id), key(), "{\"action\":\"ADD_EVIDENCE\",\"fileIds\":[\"late\"]}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTION_NOT_ALLOWED"))
                .andExpect(jsonPath("$.currentStatus").value("UNDER_REVIEW"))
                .andExpect(jsonPath("$.availableActions", empty()));
    }

    @Test
    void secondSubmitWithNewKeyIsConflict() throws Exception {
        String id = submittedClaim("100");

        act(asClaimant(post(actions(id))), etagOf(id), key(), submitBody("100"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.availableActions", containsInAnyOrder("ADD_EVIDENCE")));
    }

    @Test
    void claimantCannotSeeSomeoneElsesClaim() throws Exception {
        String id = draft();
        mvc.perform(get("/claims/" + id).header("X-User-Id", "someone-else").header("X-User-Role", "CLAIMANT"))
                .andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- double submit (idempotency)

    @Test
    void retriedSubmitWithSameKeyReplaysOriginalResponse() throws Exception {
        String id = draft();
        String key = key();
        String body = submitBody("2500");

        MvcResult first = act(asClaimant(post(actions(id))), "\"0\"", key, body)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "false"))
                .andReturn();

        // mobile lost the response and retries the identical request (same key, same stale If-Match)
        MvcResult retry = act(asClaimant(post(actions(id))), "\"0\"", key, body)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andReturn();

        assertThat(retry.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(etagOf(id)).isEqualTo("\"1\""); // applied exactly once
    }

    @Test
    void retriedCreateWithSameKeyReturnsSameDraft() throws Exception {
        String key = key();
        String id1 = JsonPath.read(mvc.perform(asClaimant(post("/claims")).header("Idempotency-Key", key))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        String id2 = JsonPath.read(mvc.perform(asClaimant(post("/claims")).header("Idempotency-Key", key))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString(), "$.id");
        assertThat(id2).isEqualTo(id1);
    }

    @Test
    void sameKeyWithDifferentBodyIsRejected() throws Exception {
        String id = draft();
        String key = key();
        act(asClaimant(post(actions(id))), "\"0\"", key, submitBody("100")).andExpect(status().isOk());

        act(asClaimant(post(actions(id))), "\"1\"", key, submitBody("999"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void stateChangeWithoutIdempotencyKeyOrIfMatchIsPreconditionRequired() throws Exception {
        String id = draft();

        mvc.perform(asClaimant(post(actions(id))).header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON).content(submitBody("1")))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));

        mvc.perform(asClaimant(post(actions(id))).header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON).content(submitBody("1")))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("IF_MATCH_REQUIRED"));
    }

    @Test
    void concurrentDuplicateSubmitsApplyExactlyOnce() throws Exception {
        String id = draft();
        String key = key();
        String body = submitBody("777");

        List<Integer> statuses = runConcurrently(5, () ->
                act(asClaimant(post(actions(id))), "\"0\"", key, body).andReturn().getResponse().getStatus());

        assertThat(statuses).contains(200);
        assertThat(statuses).allMatch(s -> s == 200 || s == 409 || s == 412);
        assertThat(etagOf(id)).isEqualTo("\"1\""); // one transition, never two
    }

    // ---------------------------------------------------------------- lost update (two adjusters)

    @Test
    void secondAdjusterWithStaleEtagGetsPreconditionFailed() throws Exception {
        String id = underReviewClaim("1000");
        String etagSeenByBoth = etagOf(id);

        act(asAdjuster(post(actions(id)), ADJUSTER_A), etagSeenByBoth, key(), "{\"action\":\"APPROVE\",\"approvedAmount\":800}")
                .andExpect(status().isOk());

        act(asAdjuster(post(actions(id)), ADJUSTER_B), etagSeenByBoth, key(), "{\"action\":\"REJECT\",\"reason\":\"fraud\"}")
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"))
                .andExpect(jsonPath("$.currentStatus").value("APPROVED"))
                .andExpect(header().exists("ETag"));

        mvc.perform(asAdjuster(get("/claims/" + id), ADJUSTER_A))
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.approvedAmount").value(800))
                .andExpect(jsonPath("$.rejectReason").doesNotExist());
    }

    @Test
    void concurrentApproveAndRejectOnlyOneWins() throws Exception {
        for (int round = 0; round < 5; round++) {
            String id = underReviewClaim("1000");
            String etag = etagOf(id);

            List<Integer> statuses = runConcurrently(List.of(
                    () -> act(asAdjuster(post(actions(id)), ADJUSTER_A), etag, key(),
                            "{\"action\":\"APPROVE\",\"approvedAmount\":900}").andReturn().getResponse().getStatus(),
                    () -> act(asAdjuster(post(actions(id)), ADJUSTER_B), etag, key(),
                            "{\"action\":\"REJECT\",\"reason\":\"duplicate claim\"}").andReturn().getResponse().getStatus()));

            assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
            assertThat(statuses).filteredOn(s -> s != 200).allMatch(s -> s == 409 || s == 412);
            assertThat(etagOf(id)).isEqualTo(ETags.of(Long.parseLong(etag.replace("\"", "")) + 1));
        }
    }

    // ---------------------------------------------------------------- helpers

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static String actions(String id) {
        return "/claims/" + id + "/actions";
    }

    private static String submitBody(String amount) {
        return """
                {"action":"SUBMIT_CLAIM","policyNumber":"POL-2026-0001","incidentDate":"%s","amount":%s}
                """.formatted(LocalDate.now().minusDays(3), amount);
    }

    private static MockHttpServletRequestBuilder asClaimant(MockHttpServletRequestBuilder builder) {
        return builder.header("X-User-Id", CLAIMANT).header("X-User-Role", "CLAIMANT");
    }

    private static MockHttpServletRequestBuilder asAdjuster(MockHttpServletRequestBuilder builder, String adjusterId) {
        return builder.header("X-User-Id", adjusterId).header("X-User-Role", "ADJUSTER");
    }

    private org.springframework.test.web.servlet.ResultActions act(MockHttpServletRequestBuilder builder, String ifMatch,
                                                                   String idempotencyKey, String body) throws Exception {
        return mvc.perform(builder.header("If-Match", ifMatch).header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String draft() throws Exception {
        return JsonPath.read(mvc.perform(asClaimant(post("/claims")).header("Idempotency-Key", key()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private String etagOf(String id) throws Exception {
        return mvc.perform(asAdjuster(get("/claims/" + id), ADJUSTER_A)).andExpect(status().isOk())
                .andReturn().getResponse().getHeader("ETag");
    }

    private String submittedClaim(String amount) throws Exception {
        String id = draft();
        act(asClaimant(post(actions(id))), etagOf(id), key(), submitBody(amount)).andExpect(status().isOk());
        return id;
    }

    private String underReviewClaim(String amount) throws Exception {
        String id = submittedClaim(amount);
        act(asAdjuster(post(actions(id)), ADJUSTER_A), etagOf(id), key(), "{\"action\":\"START_REVIEW\"}")
                .andExpect(status().isOk());
        return id;
    }

    private static List<Integer> runConcurrently(int copies, Callable<Integer> task) throws Exception {
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < copies; i++) {
            tasks.add(task);
        }
        return runConcurrently(tasks);
    }

    private static List<Integer> runConcurrently(List<Callable<Integer>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get());
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }
}
