package com.example.merchant.api;

import com.example.merchant.application.port.WorkflowPort;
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

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = "camunda.client.enabled=false")
@AutoConfigureMockMvc
class MerchantOnboardingActionApiTest {

    static final RequestPostProcessor SOMCHAI = user("somchai").roles("MERCHANT");
    static final RequestPostProcessor MALEE = user("malee").roles("MERCHANT");
    static final RequestPostProcessor REVIEWER = user("rita").roles("REVIEWER");
    static final AtomicInteger KEYS = new AtomicInteger();

    static final String BUSINESS = "{\"action\":\"SUBMIT_BUSINESS_INFO\",\"data\":{\"shopName\":\"Khao Man Gai\",\"registrationNumber\":\"0105556000001\"}}";
    static final String BANK = "{\"action\":\"SUBMIT_BANK_ACCOUNT\",\"data\":{\"bankCode\":\"004\",\"accountNumber\":\"1234567890\"}}";
    static final String KYC = "{\"action\":\"SUBMIT_KYC_DOCUMENTS\",\"data\":{\"documentIds\":[\"doc-1\",\"doc-2\"]}}";
    static final String SUBMIT = "{\"action\":\"SUBMIT\",\"data\":{\"termsAccepted\":true}}";
    static final String REJECT = "{\"action\":\"REJECT\",\"data\":{\"reason\":\"registration number not found\"}}";
    static final String WITHDRAW = "{\"action\":\"WITHDRAW\",\"data\":{\"reason\":\"not ready\"}}";

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @MockitoBean WorkflowPort workflow;

    UUID id;
    String etag;

    @BeforeEach
    void open() throws Exception {
        MvcResult r = mvc.perform(post("/merchant-onboardings").with(SOMCHAI)).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(r.getResponse().getHeader("Location")).endsWith("/merchant-onboardings/" + body(r).get("id").asString());
        id = UUID.fromString(body(r).get("id").asString());
        etag = r.getResponse().getHeader("ETag");
    }

    MvcResult act(RequestPostProcessor who, String ifMatch, String key, String body) throws Exception {
        var req = post("/merchant-onboardings/{id}/actions", id).with(who)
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

    MvcResult act(String body) throws Exception {
        return act(SOMCHAI, body);
    }

    JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    void fillAllSteps() throws Exception {
        assertThat(act(BUSINESS).getResponse().getStatus()).isEqualTo(200);
        assertThat(act(BANK).getResponse().getStatus()).isEqualTo(200);
        assertThat(act(KYC).getResponse().getStatus()).isEqualTo(200);
    }

    static void assertProblem(MvcResult r, int status, String typeSuffix) throws Exception {
        assertThat(r.getResponse().getStatus()).isEqualTo(status);
        assertThat(r.getResponse().getContentType()).isEqualTo("application/problem+json");
        assertThat(r.getResponse().getContentAsString()).contains("\"type\":\"https://api.example.com/problems/" + typeSuffix + "\"");
    }

    @Test
    void happyPathSubmitStartsCamundaAfterCommitAndReviewerRejectPublishesMessage() throws Exception {
        assertThat(etag).isEqualTo("\"0\"");
        MvcResult r1 = act(BUSINESS);
        assertThat(r1.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
        assertThat(body(r1).get("status").asString()).isEqualTo("BUSINESS_INFO_SUBMITTED");
        MvcResult r2 = act(BANK);
        assertThat(body(r2).get("bankAccount").get("accountNumberMasked").asString()).isEqualTo("******7890");
        act(KYC);
        // step drafts never reach the engine
        verify(workflow, after(300).never()).startOnboardingProcess(any(), anyMap());

        MvcResult submitted = act(SUBMIT);
        assertThat(submitted.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(submitted).get("status").asString()).isEqualTo("SUBMITTED");
        assertThat(body(submitted).get("allowedActions")).isEmpty(); // merchant can do nothing more
        verify(workflow, timeout(5000)).startOnboardingProcess(eq(id),
                eq(Map.of("onboardingId", id.toString(), "merchantId", "somchai", "kycDocumentCount", 2)));

        MvcResult asReviewer = mvc.perform(get("/merchant-onboardings/{id}", id).with(REVIEWER)).andReturn();
        assertThat(body(asReviewer).get("allowedActions").findValuesAsString("action")).containsExactly("REJECT");

        MvcResult rejected = act(REVIEWER, REJECT);
        assertThat(rejected.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(rejected).get("status").asString()).isEqualTo("REJECTED");
        assertThat(body(rejected).get("rejection").get("reason").asString()).isEqualTo("registration number not found");
        assertThat(body(rejected).get("rejection").get("rejectedBy").asString()).isEqualTo("rita");
        verify(workflow, timeout(5000)).publishMessage(eq("merchant-onboarding-rejected"), eq(id), any(),
                eq(Map.of("rejectedBy", "rita", "rejectReason", "registration number not found")));
    }

    @Test
    void allowedActionsDependOnStatusAndRole() throws Exception {
        MvcResult asMerchant = mvc.perform(get("/merchant-onboardings/{id}", id).with(SOMCHAI)).andReturn();
        MvcResult asReviewer = mvc.perform(get("/merchant-onboardings/{id}", id).with(REVIEWER)).andReturn();
        assertThat(asMerchant.getResponse().getHeader("ETag")).isEqualTo("\"0\"");
        assertThat(body(asMerchant).get("allowedActions").findValuesAsString("action"))
                .containsExactly("SUBMIT_BUSINESS_INFO", "WITHDRAW");
        assertThat(body(asMerchant).get("allowedActions").get(0).get("href").asString())
                .isEqualTo("/merchant-onboardings/" + id + "/actions");
        assertThat(body(asReviewer).get("allowedActions")).isEmpty();
        fillAllSteps();
        MvcResult afterKyc = mvc.perform(get("/merchant-onboardings/{id}", id).with(SOMCHAI)).andReturn();
        assertThat(body(afterKyc).get("allowedActions").findValuesAsString("action"))
                .containsExactly("SUBMIT_KYC_DOCUMENTS", "SUBMIT", "WITHDRAW");
    }

    @Test
    void wrongStateIs409() throws Exception {
        MvcResult r = act(BANK);
        assertProblem(r, 409, "action-not-allowed");
        assertThat(body(r).get("currentStatus").asString()).isEqualTo("DRAFT");
        assertThat(body(r).get("action").asString()).isEqualTo("SUBMIT_BANK_ACCOUNT");
    }

    @Test
    void submitBeforeKycIs409() throws Exception {
        act(BUSINESS);
        act(BANK);
        assertProblem(act(SUBMIT), 409, "action-not-allowed");
    }

    @Test
    void withdrawBeforeSubmitWorksAndDoesNotTouchCamunda() throws Exception {
        act(BUSINESS);
        MvcResult r = act(WITHDRAW);
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(r).get("status").asString()).isEqualTo("WITHDRAWN");
        assertThat(body(r).get("allowedActions")).isEmpty();
        verify(workflow, after(300).never()).startOnboardingProcess(any(), anyMap());
        verify(workflow, never()).publishMessage(any(), any(), any(), anyMap());
    }

    @Test
    void withdrawAfterSubmitIs409() throws Exception {
        fillAllSteps();
        act(SUBMIT);
        assertProblem(act(WITHDRAW), 409, "action-not-allowed");
    }

    @Test
    void rejectBeforeSubmitIs409() throws Exception {
        fillAllSteps();
        assertProblem(act(REVIEWER, REJECT), 409, "action-not-allowed");
    }

    @Test
    void submitWithoutAcceptingTermsIs400() throws Exception {
        fillAllSteps();
        MvcResult r = act("{\"action\":\"SUBMIT\",\"data\":{\"termsAccepted\":false}}");
        assertProblem(r, 400, "invalid-payload");
        assertThat(body(r).get("errors").findValuesAsString("pointer")).containsExactly("/data/termsAccepted");
    }

    @Test
    void rejectWithoutReasonIs400() throws Exception {
        fillAllSteps();
        act(SUBMIT);
        MvcResult r = act(REVIEWER, "{\"action\":\"REJECT\",\"data\":{\"reason\":\" \"}}");
        assertProblem(r, 400, "invalid-payload");
        assertThat(body(r).get("errors").findValuesAsString("pointer")).containsExactly("/data/reason");
    }

    @Test
    void unknownActionIs400WithSupportedActions() throws Exception {
        MvcResult r = act("{\"action\":\"APPROVE\",\"data\":{}}");
        assertProblem(r, 400, "unknown-action");
        assertThat(body(r).get("supportedActions").valueStream().map(JsonNode::asString).toList())
                .containsExactly("REJECT", "SUBMIT", "SUBMIT_BANK_ACCOUNT", "SUBMIT_BUSINESS_INFO",
                        "SUBMIT_KYC_DOCUMENTS", "WITHDRAW");
    }

    @Test
    void missingActionIs400WithPointer() throws Exception {
        MvcResult r = act("{\"data\":{}}");
        assertProblem(r, 400, "invalid-payload");
        assertThat(body(r).get("errors").get(0).get("pointer").asString()).isEqualTo("/action");
    }

    @Test
    void invalidDataIs400WithPointers() throws Exception {
        MvcResult unknownField = act("{\"action\":\"SUBMIT_BUSINESS_INFO\",\"data\":{\"shopName\":\"A\",\"registrationNumber\":\"0105556000001\",\"bankCode\":\"004\"}}");
        assertProblem(unknownField, 400, "invalid-payload");
        assertThat(body(unknownField).get("errors").findValuesAsString("pointer")).containsExactly("/data/bankCode");
        MvcResult invalid = act("{\"action\":\"SUBMIT_BUSINESS_INFO\",\"data\":{\"shopName\":\"\",\"registrationNumber\":\"12345\"}}");
        assertThat(body(invalid).get("errors").findValuesAsString("pointer"))
                .containsExactly("/data/registrationNumber", "/data/shopName");
        act(BUSINESS);
        MvcResult badAccount = act("{\"action\":\"SUBMIT_BANK_ACCOUNT\",\"data\":{\"bankCode\":\"004\",\"accountNumber\":\"123\"}}");
        assertThat(body(badAccount).get("errors").findValuesAsString("pointer")).containsExactly("/data/accountNumber");
        act(BANK);
        MvcResult noDocs = act("{\"action\":\"SUBMIT_KYC_DOCUMENTS\",\"data\":{\"documentIds\":[]}}");
        assertThat(body(noDocs).get("errors").findValuesAsString("pointer")).containsExactly("/data/documentIds");
    }

    @Test
    void missingIfMatchIs428AndStaleIs412() throws Exception {
        assertProblem(act(SOMCHAI, null, "key-no-if-match-1", BUSINESS), 428, "precondition-required");
        act(BUSINESS); // version 0 -> 1
        MvcResult stale = act(SOMCHAI, "\"0\"", "key-stale-0001", BUSINESS);
        assertProblem(stale, 412, "stale-version");
        assertThat(stale.getResponse().getHeader("ETag")).isEqualTo("\"1\"");
        assertThat(act(SOMCHAI, "W/\"1\"", "key-weak-00001", BUSINESS).getResponse().getStatus()).isEqualTo(412);
    }

    @Test
    void missingOrBadIdempotencyKeyIs400() throws Exception {
        MvcResult missing = act(SOMCHAI, etag, null, BUSINESS);
        assertProblem(missing, 400, "invalid-payload");
        assertThat(body(missing).get("errors").get(0).get("header").asString()).isEqualTo("Idempotency-Key");
        MvcResult bad = act(SOMCHAI, etag, "x", BUSINESS);
        assertProblem(bad, 400, "invalid-payload");
        assertThat(body(bad).get("errors").get(0).get("header").asString()).isEqualTo("Idempotency-Key");
    }

    @Test
    void sameKeySamePayloadReplaysAndDifferentPayloadIs422() throws Exception {
        String startEtag = etag;
        MvcResult first = act(SOMCHAI, startEtag, "key-replay-0001", BUSINESS);
        MvcResult again = act(SOMCHAI, startEtag, "key-replay-0001", BUSINESS);
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(again.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(again.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        String reordered = "{\"data\":{\"registrationNumber\":\"0105556000001\",\"shopName\":\"Khao Man Gai\"},\"action\":\"SUBMIT_BUSINESS_INFO\"}";
        assertThat(act(SOMCHAI, startEtag, "key-replay-0001", reordered).getResponse().getStatus()).isEqualTo(200);
        MvcResult different = act(SOMCHAI, startEtag, "key-replay-0001", BUSINESS.replace("Khao Man Gai", "Other Shop"));
        assertProblem(different, 422, "idempotency-key-reused");
        MvcResult current = mvc.perform(get("/merchant-onboardings/{id}", id).with(SOMCHAI)).andReturn();
        assertThat(body(current).get("version").asLong()).isEqualTo(1);
    }

    @Test
    void submitReplayDoesNotStartASecondProcess() throws Exception {
        fillAllSteps();
        String before = etag;
        act(SOMCHAI, before, "key-submit-0001", SUBMIT);
        MvcResult replay = act(SOMCHAI, before, "key-submit-0001", SUBMIT);
        assertThat(replay.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        verify(workflow, after(500).times(1)).startOnboardingProcess(eq(id), anyMap());
    }

    @Test
    void perActionAuthorization() throws Exception {
        assertProblem(act(REVIEWER, BUSINESS), 403, "forbidden-action");
        assertProblem(act(REVIEWER, WITHDRAW), 403, "forbidden-action");
        fillAllSteps();
        act(SUBMIT);
        // merchant may not reject its own request, even with a valid body
        assertProblem(act(SOMCHAI, REJECT), 403, "forbidden-action");
        // the 403 comes before validation: an invalid body still gets 403, not 400
        assertProblem(act(SOMCHAI, "{\"action\":\"REJECT\",\"data\":{}}"), 403, "forbidden-action");
    }

    @Test
    void otherMerchantGets404() throws Exception {
        assertProblem(act(MALEE, WITHDRAW), 404, "not-found");
        MvcResult get = mvc.perform(get("/merchant-onboardings/{id}", id).with(MALEE)).andReturn();
        assertProblem(get, 404, "not-found");
    }

    @Test
    void reviewerCannotOpenARequest() throws Exception {
        assertThat(mvc.perform(post("/merchant-onboardings").with(REVIEWER)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
    }

    @Test
    void anonymousIs401() throws Exception {
        assertThat(mvc.perform(get("/merchant-onboardings/{id}", id)).andReturn().getResponse().getStatus())
                .isEqualTo(401);
    }
}
