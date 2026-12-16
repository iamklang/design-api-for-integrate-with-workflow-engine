package com.example.loan.api;

import com.example.loan.application.port.WorkflowPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = "camunda.client.enabled=false")
@AutoConfigureMockMvc
class LoanActionApiTest {

    static final RequestPostProcessor ALICE = user("alice").roles("APPLICANT");
    static final RequestPostProcessor BOB = user("bob").roles("APPLICANT");
    static final RequestPostProcessor OLIVIA = user("olivia").roles("OFFICER");
    static final AtomicInteger KEYS = new AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @MockitoBean WorkflowPort workflow;

    UUID id;
    String etag;

    @BeforeEach
    void open() throws Exception {
        MvcResult r = mvc.perform(post("/loan-applications").with(ALICE)).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        id = UUID.fromString(body(r).get("id").asString());
        etag = r.getResponse().getHeader("ETag");
    }

    MvcResult act(RequestPostProcessor who, String ifMatch, String key, String body) throws Exception {
        var req = post("/loan-applications/{id}/actions", id).with(who)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (ifMatch != null) req.header("If-Match", ifMatch);
        if (key != null) req.header("Idempotency-Key", key);
        MvcResult r = mvc.perform(req).andReturn();
        if (r.getResponse().getStatus() == 200) etag = r.getResponse().getHeader("ETag");
        return r;
    }

    MvcResult act(String body) throws Exception {
        return act(ALICE, etag, "key-" + KEYS.incrementAndGet() + "-abcdef", body);
    }

    JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    static void print(String label, MvcResult r) throws Exception {
        System.out.println("EXB " + label + " -> " + r.getResponse().getStatus()
                + " ct=" + r.getResponse().getContentType()
                + " etag=" + r.getResponse().getHeader("ETag")
                + " body=" + r.getResponse().getContentAsString());
    }

    static final String PERSONAL = "{\"action\":\"SUBMIT_PERSONAL_INFO\",\"data\":{\"fullName\":\"Alice A.\",\"birthDate\":\"1990-04-01\"}}";
    static final String INCOME = "{\"action\":\"SUBMIT_INCOME\",\"data\":{\"monthlyIncome\":55000,\"employerName\":\"ACME\"}}";
    static final String DOCS = "{\"action\":\"SUBMIT_DOCUMENTS\",\"data\":{\"documentIds\":[\"doc-1\",\"doc-2\"]}}";
    static final String CONFIRM = "{\"action\":\"CONFIRM\",\"data\":{\"termsAccepted\":true}}";

    @Test
    void happyPathEndsConfirmedAndNotifiesCamundaAfterCommit() throws Exception {
        assertThat(etag).isEqualTo("\"0\"");
        verify(workflow, timeout(5000)).startLoanProcess(eq(id), anyMap());

        MvcResult r1 = act(PERSONAL);
        print("personal", r1);
        assertThat(r1.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
        act(INCOME);
        act(DOCS);
        MvcResult done = act(CONFIRM);
        print("confirm", done);
        assertThat(body(done).get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(body(done).get("allowedActions")).isEmpty();
        verify(workflow, timeout(5000)).publishMessage(eq("loan-application-confirmed"), eq(id), any(), anyMap());
    }

    @Test
    void allowedActionsDependOnStatusAndRole() throws Exception {
        MvcResult asAlice = mvc.perform(get("/loan-applications/{id}", id).with(ALICE)).andReturn();
        MvcResult asOfficer = mvc.perform(get("/loan-applications/{id}", id).with(OLIVIA)).andReturn();
        print("get alice", asAlice);
        print("get officer", asOfficer);
        assertThat(body(asAlice).get("allowedActions").findValuesAsString("action"))
                .containsExactly("SUBMIT_PERSONAL_INFO", "CANCEL");
        assertThat(body(asOfficer).get("allowedActions").findValuesAsString("action"))
                .containsExactly("CANCEL");
    }

    @Test
    void wrongStateIs409() throws Exception {
        MvcResult r = act(INCOME);
        print("wrong state", r);
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(r).get("type").asString()).endsWith("/action-not-allowed");
        assertThat(r.getResponse().getContentType()).isEqualTo("application/problem+json");
    }

    @Test
    void unknownActionIs400() throws Exception {
        MvcResult r = act("{\"action\":\"FLY\",\"data\":{}}");
        print("unknown action", r);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r).get("type").asString()).endsWith("/unknown-action");
    }

    @Test
    void missingActionIs400WithPointer() throws Exception {
        MvcResult r = act("{\"data\":{}}");
        print("missing action", r);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r).get("errors").get(0).get("pointer").asString()).isEqualTo("/action");
    }

    @Test
    void invalidDataIs400WithPointers() throws Exception {
        MvcResult r = act("{\"action\":\"SUBMIT_PERSONAL_INFO\",\"data\":{\"fullName\":\"\",\"birthDate\":\"2999-01-01\",\"monthlyIncome\":1}}");
        print("invalid data", r);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r).get("errors").findValuesAsString("pointer")).containsExactly("/data/monthlyIncome");
        MvcResult r2 = act("{\"action\":\"SUBMIT_PERSONAL_INFO\",\"data\":{\"fullName\":\"\",\"birthDate\":\"2999-01-01\"}}");
        print("invalid data 2", r2);
        assertThat(body(r2).get("errors").findValuesAsString("pointer")).containsExactly("/data/birthDate", "/data/fullName");
    }

    @Test
    void missingIfMatchIs428AndStaleIs412() throws Exception {
        MvcResult missing = act(ALICE, null, "key-no-if-match-1", PERSONAL);
        print("no if-match", missing);
        assertThat(missing.getResponse().getStatus()).isEqualTo(428);
        act(PERSONAL); // version 0 -> 1
        MvcResult stale = act(ALICE, "\"0\"", "key-stale-0001", PERSONAL);
        print("stale", stale);
        assertThat(stale.getResponse().getStatus()).isEqualTo(412);
        assertThat(stale.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
    }

    @Test
    void missingOrBadIdempotencyKeyIs400() throws Exception {
        MvcResult r = act(ALICE, etag, null, PERSONAL);
        print("no idempotency key", r);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        MvcResult bad = act(ALICE, etag, "x", PERSONAL);
        print("bad idempotency key", bad);
        assertThat(bad.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void sameKeySamePayloadReplaysAndDifferentPayloadIs422() throws Exception {
        String startEtag = etag;
        MvcResult first = act(ALICE, startEtag, "key-replay-0001", PERSONAL);
        MvcResult again = act(ALICE, startEtag, "key-replay-0001", PERSONAL);
        print("replay", again);
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(again.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(again.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        String reordered = "{\"data\":{\"birthDate\":\"1990-04-01\",\"fullName\":\"Alice A.\"},\"action\":\"SUBMIT_PERSONAL_INFO\"}";
        assertThat(act(ALICE, startEtag, "key-replay-0001", reordered).getResponse().getStatus()).isEqualTo(200);
        MvcResult different = act(ALICE, startEtag, "key-replay-0001", PERSONAL.replace("Alice A.", "Mallory"));
        print("key reused", different);
        assertThat(different.getResponse().getStatus()).isEqualTo(422);
        MvcResult current = mvc.perform(get("/loan-applications/{id}", id).with(ALICE)).andReturn();
        assertThat(body(current).get("version").asLong()).isEqualTo(1);
    }

    @Test
    void perActionAuthorization() throws Exception {
        MvcResult officerSubmits = act(OLIVIA, etag, "key-officer-0001", PERSONAL);
        print("officer submits", officerSubmits);
        assertThat(officerSubmits.getResponse().getStatus()).isEqualTo(403);
        MvcResult bobCancels = act(BOB, etag, "key-bob-000001", "{\"action\":\"CANCEL\",\"data\":{}}");
        print("other applicant", bobCancels);
        assertThat(bobCancels.getResponse().getStatus()).isEqualTo(404);
        MvcResult officerCancels = act(OLIVIA, etag, "key-officer-0002", "{\"action\":\"CANCEL\",\"data\":{\"reason\":\"duplicate\"}}");
        assertThat(body(officerCancels).get("status").asString()).isEqualTo("CANCELLED");
        verify(workflow, timeout(5000)).publishMessage(eq("loan-application-cancelled"), eq(id), any(), anyMap());
    }
}
