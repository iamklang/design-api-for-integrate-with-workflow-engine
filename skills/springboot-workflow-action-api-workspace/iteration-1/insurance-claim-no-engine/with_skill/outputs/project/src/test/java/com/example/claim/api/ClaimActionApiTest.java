package com.example.claim.api;

import com.example.claim.domain.ActionType;
import com.example.claim.domain.ClaimActionAccepted;
import com.example.claim.domain.ClaimOpened;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
class ClaimActionApiTest {

    static final RequestPostProcessor CAROL = user("carol").roles("CLAIMANT");
    static final RequestPostProcessor DAVE = user("dave").roles("CLAIMANT");
    static final RequestPostProcessor ADAM = user("adam").roles("ADJUSTER");
    static final RequestPostProcessor BETH = user("beth").roles("ADJUSTER");
    static final AtomicInteger KEYS = new AtomicInteger();

    static final String SUBMIT = "{\"action\":\"SUBMIT_CLAIM\",\"data\":{\"policyNumber\":\"POL-123\",\"incidentDate\":\"2026-01-10\",\"amount\":10000}}";
    static final String EVIDENCE = "{\"action\":\"ADD_EVIDENCE\",\"data\":{\"fileIds\":[\"file-1\",\"file-2\"]}}";
    static final String START_REVIEW = "{\"action\":\"START_REVIEW\"}";
    static final String APPROVE = "{\"action\":\"APPROVE\",\"data\":{\"approvedAmount\":8000}}";
    static final String REJECT = "{\"action\":\"REJECT\",\"data\":{\"reason\":\"not covered by policy\"}}";

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired ApplicationEvents events;

    UUID id;
    String etag;

    @BeforeEach
    void open() throws Exception {
        MvcResult r = mvc.perform(post("/claims").with(CAROL)).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        id = UUID.fromString(body(r).get("id").asString());
        etag = r.getResponse().getHeader("ETag");
    }

    MvcResult act(RequestPostProcessor who, String ifMatch, String key, String body) throws Exception {
        var req = post("/claims/{id}/actions", id).with(who)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (ifMatch != null) req.header("If-Match", ifMatch);
        if (key != null) req.header("Idempotency-Key", key);
        MvcResult r = mvc.perform(req).andReturn();
        if (r.getResponse().getStatus() == 200) etag = r.getResponse().getHeader("ETag");
        return r;
    }

    MvcResult act(RequestPostProcessor who, String body) throws Exception {
        return act(who, etag, "key-" + KEYS.incrementAndGet() + "-abcdef", body);
    }

    MvcResult fetch(RequestPostProcessor who) throws Exception {
        return mvc.perform(get("/claims/{id}", id).with(who)).andReturn();
    }

    JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    List<String> allowed(MvcResult r) throws Exception {
        return body(r).get("allowedActions").findValuesAsString("action");
    }

    static void print(String label, MvcResult r) throws Exception {
        System.out.println("EXB " + label + " -> " + r.getResponse().getStatus()
                + " ct=" + r.getResponse().getContentType()
                + " etag=" + r.getResponse().getHeader("ETag")
                + " body=" + r.getResponse().getContentAsString());
    }

    void toUnderReview() throws Exception {
        assertThat(act(CAROL, SUBMIT).getResponse().getStatus()).isEqualTo(200);
        assertThat(act(ADAM, START_REVIEW).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void happyPathToApprovedWithEtagsAndEvents() throws Exception {
        assertThat(etag).isEqualTo("\"0\"");
        MvcResult ev = act(CAROL, EVIDENCE);
        assertThat(ev.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
        assertThat(body(ev).get("status").asString()).isEqualTo("DRAFT");
        MvcResult sub = act(CAROL, SUBMIT);
        print("submit", sub);
        assertThat(body(sub).get("status").asString()).isEqualTo("SUBMITTED");
        MvcResult rev = act(ADAM, START_REVIEW);
        assertThat(body(rev).get("status").asString()).isEqualTo("UNDER_REVIEW");
        assertThat(body(rev).get("reviewerId").asString()).isEqualTo("adam");
        MvcResult done = act(ADAM, APPROVE);
        print("approve", done);
        assertThat(done.getResponse().getHeader("ETag")).isEqualTo("\"4\"");
        assertThat(body(done).get("status").asString()).isEqualTo("APPROVED");
        assertThat(body(done).get("approvedAmount").decimalValue()).isEqualByComparingTo("8000");
        assertThat(body(done).get("evidenceFileIds").toString()).isEqualTo("[\"file-1\",\"file-2\"]");
        assertThat(allowed(done)).isEmpty();

        assertThat(events.stream(ClaimOpened.class).filter(e -> e.claimId().equals(id))).hasSize(1);
        assertThat(events.stream(ClaimActionAccepted.class).filter(e -> e.claimId().equals(id)).map(ClaimActionAccepted::action))
                .containsExactly(ActionType.ADD_EVIDENCE, ActionType.SUBMIT_CLAIM, ActionType.START_REVIEW, ActionType.APPROVE);
    }

    @Test
    void rejectPath() throws Exception {
        toUnderReview();
        MvcResult r = act(BETH, REJECT);
        assertThat(body(r).get("status").asString()).isEqualTo("REJECTED");
        assertThat(body(r).get("rejectionReason").asString()).isEqualTo("not covered by policy");
        assertThat(body(r).get("decidedBy").asString()).isEqualTo("beth");
    }

    @Test
    void allowedActionsDependOnStatusAndRole() throws Exception {
        assertThat(allowed(fetch(CAROL))).containsExactly("SUBMIT_CLAIM", "ADD_EVIDENCE");
        assertThat(allowed(fetch(ADAM))).isEmpty();
        act(CAROL, SUBMIT);
        MvcResult submitted = fetch(CAROL);
        print("get submitted (claimant)", submitted);
        assertThat(allowed(submitted)).containsExactly("SUBMIT_CLAIM", "ADD_EVIDENCE");
        assertThat(body(submitted).get("allowedActions").get(0).get("href").asString()).isEqualTo("/claims/" + id + "/actions");
        assertThat(allowed(fetch(ADAM))).containsExactly("START_REVIEW");
        act(ADAM, START_REVIEW);
        assertThat(allowed(fetch(CAROL))).isEmpty();
        assertThat(allowed(fetch(ADAM))).containsExactly("APPROVE", "REJECT");
        assertThat(fetch(ADAM).getResponse().getHeader("ETag")).isEqualTo("\"2\"");
    }

    @Test
    void wrongStatusIs409() throws Exception {
        MvcResult r = act(ADAM, APPROVE);
        print("approve draft", r);
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(r.getResponse().getContentType()).isEqualTo("application/problem+json");
        assertThat(body(r).get("type").asString()).isEqualTo("https://api.example.com/problems/action-not-allowed");
        assertThat(body(r).get("currentStatus").asString()).isEqualTo("DRAFT");

        toUnderReview();
        MvcResult late = act(CAROL, EVIDENCE);
        assertThat(late.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(late).get("currentStatus").asString()).isEqualTo("UNDER_REVIEW");
    }

    @Test
    void unknownAndMissingActionAre400() throws Exception {
        MvcResult r = act(CAROL, "{\"action\":\"PAY_OUT\",\"data\":{}}");
        print("unknown action", r);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r).get("type").asString()).endsWith("/unknown-action");
        assertThat(body(r).get("supportedActions").toString()).contains("SUBMIT_CLAIM", "APPROVE");
        MvcResult missing = act(CAROL, "{\"data\":{}}");
        assertThat(missing.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(missing).get("errors").get(0).get("pointer").asString()).isEqualTo("/action");
    }

    @Test
    void invalidSubmitDataIs400WithPointers() throws Exception {
        String future = LocalDate.now().plusDays(3).toString();
        MvcResult r = act(CAROL, "{\"action\":\"SUBMIT_CLAIM\",\"data\":{\"policyNumber\":\" \",\"incidentDate\":\"" + future + "\",\"amount\":-5}}");
        print("invalid submit", r);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r).get("type").asString()).endsWith("/invalid-payload");
        assertThat(body(r).get("errors").findValuesAsString("pointer"))
                .containsExactly("/data/amount", "/data/incidentDate", "/data/policyNumber");
        MvcResult unknownField = act(CAROL, "{\"action\":\"SUBMIT_CLAIM\",\"data\":{\"policyNumber\":\"P\",\"incidentDate\":\"2026-01-10\",\"amount\":1,\"approvedAmount\":1}}");
        assertThat(body(unknownField).get("errors").findValuesAsString("pointer")).containsExactly("/data/approvedAmount");
        assertThat(body(fetch(CAROL)).get("version").asLong()).isZero();
    }

    @Test
    void approvedAmountAboveClaimedAmountIs400OnApprovedAmount() throws Exception {
        toUnderReview();
        MvcResult r = act(ADAM, "{\"action\":\"APPROVE\",\"data\":{\"approvedAmount\":10000.01}}");
        print("approve too much", r);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r).get("type").asString()).endsWith("/invalid-payload");
        assertThat(body(r).get("errors").get(0).get("pointer").asString()).isEqualTo("/data/approvedAmount");
        assertThat(body(fetch(ADAM)).get("status").asString()).isEqualTo("UNDER_REVIEW");
        assertThat(act(ADAM, "{\"action\":\"APPROVE\",\"data\":{\"approvedAmount\":10000}}").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void missingIfMatchIs428AndStaleIs412WithCurrentEtag() throws Exception {
        MvcResult missing = act(CAROL, null, "key-no-if-match-1", SUBMIT);
        print("no if-match", missing);
        assertThat(missing.getResponse().getStatus()).isEqualTo(428);
        assertThat(body(missing).get("type").asString()).endsWith("/precondition-required");
        act(CAROL, SUBMIT); // version 0 -> 1
        MvcResult stale = act(CAROL, "\"0\"", "key-stale-0001", EVIDENCE);
        print("stale", stale);
        assertThat(stale.getResponse().getStatus()).isEqualTo(412);
        assertThat(body(stale).get("type").asString()).endsWith("/stale-version");
        assertThat(stale.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
    }

    /** Lost update: both adjusters loaded version 2; the second decision must not overwrite the first. */
    @Test
    void twoAdjustersDecidingFromTheSameVersionSecondGets412() throws Exception {
        toUnderReview();
        String seenByBoth = fetch(ADAM).getResponse().getHeader("ETag");
        assertThat(seenByBoth).isEqualTo("\"2\"");
        MvcResult adam = act(ADAM, seenByBoth, "adam-decision-1", APPROVE);
        MvcResult beth = act(BETH, seenByBoth, "beth-decision-1", REJECT);
        print("beth after adam", beth);
        assertThat(adam.getResponse().getStatus()).isEqualTo(200);
        assertThat(beth.getResponse().getStatus()).isEqualTo(412);
        assertThat(beth.getResponse().getHeader("ETag")).isEqualTo("\"3\"");
        MvcResult current = fetch(BETH);
        assertThat(body(current).get("status").asString()).isEqualTo("APPROVED");
        assertThat(body(current).get("decidedBy").asString()).isEqualTo("adam");
        // after re-reading, Beth sees the claim is final: no actions left for her
        assertThat(allowed(current)).isEmpty();
    }

    @Test
    void missingOrBadIdempotencyKeyIs400WithType() throws Exception {
        MvcResult r = act(CAROL, etag, null, SUBMIT);
        print("no idempotency key", r);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r).get("type").asString()).endsWith("/invalid-payload");
        assertThat(body(r).get("errors").get(0).get("header").asString()).isEqualTo("Idempotency-Key");
        MvcResult bad = act(CAROL, etag, "x", SUBMIT);
        print("bad idempotency key", bad);
        assertThat(bad.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(bad).get("errors").get(0).get("header").asString()).isEqualTo("Idempotency-Key");
    }

    /** Mobile retry after a timeout: same key, same If-Match, same body -> the original response, no second change. */
    @Test
    void mobileRetryReplaysAndDifferentBodyWithSameKeyIs422() throws Exception {
        String startEtag = etag;
        MvcResult first = act(CAROL, startEtag, "mobile-submit-0001", SUBMIT);
        MvcResult retry = act(CAROL, startEtag, "mobile-submit-0001", SUBMIT);
        print("retry", retry);
        assertThat(retry.getResponse().getStatus()).isEqualTo(200);
        assertThat(retry.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(retry.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
        assertThat(retry.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        String reordered = "{\"data\":{\"amount\":10000,\"incidentDate\":\"2026-01-10\",\"policyNumber\":\"POL-123\"},\"action\":\"SUBMIT_CLAIM\"}";
        assertThat(act(CAROL, startEtag, "mobile-submit-0001", reordered).getResponse().getStatus()).isEqualTo(200);
        MvcResult different = act(CAROL, startEtag, "mobile-submit-0001", SUBMIT.replace("10000", "99999"));
        print("key reused", different);
        assertThat(different.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(different).get("type").asString()).endsWith("/idempotency-key-reused");
        assertThat(body(fetch(CAROL)).get("version").asLong()).isEqualTo(1);
        assertThat(events.stream(ClaimActionAccepted.class).filter(e -> e.claimId().equals(id))).hasSize(1);
    }

    @Test
    void sameKeyFromAnotherUserIsAnotherScope() throws Exception {
        toUnderReview();
        assertThat(act(ADAM, etag, "shared-key-0001", APPROVE).getResponse().getStatus()).isEqualTo(200);
        // Beth's identical key is not Adam's replay: she gets 409 because the claim is already decided
        MvcResult beth = act(BETH, etag, "shared-key-0001", APPROVE);
        assertThat(beth.getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void perActionAuthorization() throws Exception {
        MvcResult adjusterSubmits = act(ADAM, SUBMIT);
        print("adjuster submits", adjusterSubmits);
        assertThat(adjusterSubmits.getResponse().getStatus()).isEqualTo(403);
        assertThat(body(adjusterSubmits).get("type").asString()).endsWith("/forbidden-action");
        act(CAROL, SUBMIT);
        MvcResult claimantReviews = act(CAROL, START_REVIEW);
        assertThat(claimantReviews.getResponse().getStatus()).isEqualTo(403);
        MvcResult otherClaimant = act(DAVE, EVIDENCE);
        print("other claimant", otherClaimant);
        assertThat(otherClaimant.getResponse().getStatus()).isEqualTo(404);
        assertThat(fetch(DAVE).getResponse().getStatus()).isEqualTo(404);
        // only claimants may open claims
        assertThat(mvc.perform(post("/claims").with(ADAM)).andReturn().getResponse().getStatus()).isEqualTo(403);
    }
}
