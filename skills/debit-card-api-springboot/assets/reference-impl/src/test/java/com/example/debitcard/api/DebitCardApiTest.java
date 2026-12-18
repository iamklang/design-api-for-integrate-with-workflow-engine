package com.example.debitcard.api;

import com.example.debitcard.application.ExpiryJob;
import com.example.debitcard.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Contract tests through the whole stack (stubs on, profile "conformance"). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("conformance")
class DebitCardApiTest {

    static final MutableClock CLOCK = new MutableClock(Instant.now());

    @TestConfiguration
    static class Clocks {
        @Bean
        @Primary
        MutableClock testClock() {
            return CLOCK;
        }
    }

    static final String DOPA_OK = "{\"citizenId\":\"1103700123458\",\"laserCode\":\"JT1234567890\",\"firstNameTh\":\"สมชาย\",\"lastNameTh\":\"ใจดี\",\"dateOfBirth\":\"1990-05-17\"}";
    static final String DOPA_MISMATCH = DOPA_OK.replace("JT1234567890", "JT0000000000");

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired ExpiryJob expiryJob;

    String customer;
    String id;
    String etag;

    RequestPostProcessor as(String sub, boolean mfa, String... roles) {
        return jwt().jwt(j -> {
            j.subject(sub).claim("client_id", "mobile-app").claim("auth_time", CLOCK.instant().minusSeconds(10));
            if (mfa) {
                j.claim("acr", "urn:bank:acr:mfa");
            }
        }).authorities(java.util.Arrays.stream(roles.length == 0 ? new String[]{"CUSTOMER"} : roles)
                .map(r -> (org.springframework.security.core.GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }

    static String key() {
        return "\"" + UUID.randomUUID() + "\"";
    }

    MvcResult send(MockHttpServletRequestBuilder req) throws Exception {
        return mvc.perform(req.contextPath("/v1")).andReturn();
    }

    JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    @BeforeEach
    void create() throws Exception {
        customer = "cust-" + UUID.randomUUID();
        MvcResult r = send(post("/v1/debit-card-applications").with(as(customer, false))
                .contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", key())
                .content("{\"accountNumber\":\"1234567890\",\"cardProductCode\":\"DEBIT_STANDARD\"}"));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        id = body(r).get("id").asString();
        etag = r.getResponse().getHeader("ETag");
    }

    MvcResult act(RequestPostProcessor who, String ifMatch, String key, String action, String data) throws Exception {
        MockHttpServletRequestBuilder req = post("/v1/debit-card-applications/{id}/actions", id).with(who)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"" + action + "\",\"data\":" + data + "}");
        if (ifMatch != null) req.header("If-Match", ifMatch);
        if (key != null) req.header("Idempotency-Key", key);
        MvcResult r = send(req);
        if (r.getResponse().getStatus() == 200) etag = r.getResponse().getHeader("ETag");
        return r;
    }

    MvcResult act(boolean mfa, String action, String data) throws Exception {
        return act(as(customer, mfa), etag, key(), action, data);
    }

    String documentData(MvcResult previous, String extra) throws Exception {
        JsonNode doc = body(previous).get("allowedActions").get(0).get("document");
        return "{\"documentId\":\"" + doc.get("id").asString() + "\",\"documentVersion\":\"" + doc.get("version").asString()
                + "\",\"documentDigest\":\"" + doc.get("sha256").asString() + "\"" + extra + "}";
    }

    void toPdpaAccepted() throws Exception {
        MvcResult r = act(false, "CHECK_RISK_LEVEL", "{}");
        r = act(false, "ACCEPT_MARKET_CONDUCT", documentData(r, ",\"accepted\":true"));
        r = act(false, "ACCEPT_PDPA_CONSENT", documentData(r, ",\"purposes\":[{\"purposeCode\":\"CARD_ISSUANCE\",\"granted\":true}]"));
        assertThat(body(r).get("status").asString()).isEqualTo("PDPA_CONSENT_ACCEPTED");
    }

    @Test
    void happyPathToConfirmedWithEvidenceAndNoPersonalData() throws Exception {
        toPdpaAccepted();
        MvcResult r = act(true, "VERIFY_DOPA", DOPA_OK);
        assertThat(r.getResponse().getContentAsString()).doesNotContain("1103700123458", "JT1234567890", "สมชาย", "1990-05-17");
        assertThat(body(r).at("/steps/dopa/citizenIdMasked").asString()).isEqualTo("x-xxxx-xxxxx-45-8");
        String k = key();
        r = act(as(customer, true), etag, k, "CONFIRM", "{\"termsAccepted\":true}");
        JsonNode b = body(r);
        assertThat(b.get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(b.at("/progress/completedSteps").asInt()).isEqualTo(5);
        assertThat(b.has("expiresAt")).isFalse();
        assertThat(b.at("/steps/confirmation/evidence/requestId").asString()).isEqualTo(k.replace("\"", ""));
        assertThat(b.at("/steps/confirmation/evidence/channel").asString()).isEqualTo("MOBILE_APP");
        assertThat(r.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(r.getResponse().getHeader("Deprecation")).isEqualTo("@1814400000");
    }

    @Test
    void conditionalRequestRules() throws Exception {
        assertThat(act(as(customer, false), null, key(), "CHECK_RISK_LEVEL", "{}").getResponse().getStatus()).isEqualTo(428);
        MvcResult weak = act(as(customer, false), "W/" + etag, key(), "CHECK_RISK_LEVEL", "{}");
        assertThat(weak.getResponse().getStatus()).isEqualTo(412);
        assertThat(weak.getResponse().getHeader("ETag")).isEqualTo(etag);
    }

    @Test
    void idempotencyReplayAndReuse() throws Exception {
        String k = key();
        String before = etag;
        MvcResult first = act(as(customer, false), before, k, "CHECK_RISK_LEVEL", "{}");
        MvcResult again = act(as(customer, false), before, k, "CHECK_RISK_LEVEL", "{}");
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(again.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(again.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        MvcResult reused = act(as(customer, false), before, k, "CANCEL", "{}");
        assertThat(reused.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(reused).get("type").asString()).endsWith("/idempotency-key-reused");
    }

    @Test
    void stepUpComesBeforeRoleAndCarriesTheChallenge() throws Exception {
        toPdpaAccepted();
        MvcResult r = act(false, "VERIFY_DOPA", DOPA_OK);
        assertThat(r.getResponse().getStatus()).isEqualTo(401);
        assertThat(r.getResponse().getHeader("WWW-Authenticate"))
                .isEqualTo("Bearer error=\"insufficient_user_authentication\", acr_values=\"urn:bank:acr:mfa\", max_age=300");
        assertThat(act(as(customer, false, "SUPPORT"), etag, key(), "CONFIRM", "{\"termsAccepted\":true}").getResponse().getStatus()).isEqualTo(401);
        assertThat(act(as(customer, true, "SUPPORT"), etag, key(), "CONFIRM", "{\"termsAccepted\":true}").getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void wrongStepGives409WithAllowedActions() throws Exception {
        MvcResult r = act(true, "CONFIRM", "{\"termsAccepted\":true}");
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(r).get("currentStatus").asString()).isEqualTo("DRAFT");
        assertThat(body(r).get("allowedActions").toString()).isEqualTo("[\"CHECK_RISK_LEVEL\",\"CANCEL\"]");
    }

    @Test
    void strictDataAndSafeErrorDetails() throws Exception {
        MvcResult r = act(false, "CHECK_RISK_LEVEL", "{\"citizenId\":\"1103700123458\"}");
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(r).at("/errors/0/pointer").asString()).isEqualTo("/data/citizenId");
        assertThat(r.getResponse().getContentAsString()).doesNotContain("1103700123458");
    }

    @Test
    void otherCustomersGet404() throws Exception {
        MvcResult r = send(get("/v1/debit-card-applications/{id}", id).with(as("someone-else", false)));
        assertThat(r.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void documentIsServedWithDigestAndImmutableCaching() throws Exception {
        MvcResult r = act(false, "CHECK_RISK_LEVEL", "{}");
        JsonNode doc = body(r).get("allowedActions").get(0).get("document");
        MvcResult d = send(get(doc.get("href").asString()).with(as(customer, false)));
        byte[] bytes = d.getResponse().getContentAsByteArray();
        String hex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        assertThat(hex).isEqualTo(doc.get("sha256").asString());
        assertThat(d.getResponse().getHeader("Cache-Control")).isEqualTo("public, max-age=31536000, immutable");
        assertThat(d.getResponse().getHeader("Repr-Digest")).isEqualTo("sha-256=:"
                + java.util.Base64.getEncoder().encodeToString(HexFormat.of().parseHex(hex)) + ":");
    }

    @Test
    void dopaMismatchStaysThenThirdRejects() throws Exception {
        toPdpaAccepted();
        act(true, "VERIFY_DOPA", DOPA_MISMATCH);
        act(true, "VERIFY_DOPA", DOPA_MISMATCH);
        MvcResult r = act(true, "VERIFY_DOPA", DOPA_MISMATCH);
        assertThat(body(r).get("status").asString()).isEqualTo("REJECTED");
        assertThat(body(r).at("/rejection/reasonCode").asString()).isEqualTo("DOPA_ATTEMPTS_EXCEEDED");
    }

    @Test
    void expiresAfterTtlOnReadAndByTheJob() throws Exception {
        CLOCK.advance(Duration.ofDays(30));
        try {
            MvcResult r = send(get("/v1/debit-card-applications/{id}", id).with(as(customer, false)));
            assertThat(body(r).get("status").asString()).isEqualTo("EXPIRED");
            assertThat(body(r).get("allowedActions").size()).isZero();
            assertThat(body(r).has("expiresAt")).isFalse();
            MvcResult late = act(as(customer, false), r.getResponse().getHeader("ETag"), key(), "CANCEL", "{}");
            assertThat(late.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(late).get("currentStatus").asString()).isEqualTo("EXPIRED");
            expiryJob.sweep(); // other open applications from earlier tests expire too; must not fail
        } finally {
            CLOCK.set(Instant.now());
        }
    }

    @Test
    void dependencyFailureIsNotStoredUnderTheKey() throws Exception {
        customer = "cust-flaky-" + UUID.randomUUID();
        create2();
        String k = key();
        MvcResult r = act(as(customer, false), etag, k, "CHECK_RISK_LEVEL", "{}");
        assertThat(r.getResponse().getStatus()).isEqualTo(503);
        assertThat(r.getResponse().getHeader("Retry-After")).isEqualTo("5");
        MvcResult again = act(as(customer, false), etag, k, "CHECK_RISK_LEVEL", "{}");
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(again.getResponse().getHeader("Idempotent-Replayed")).isNull();
    }

    private void create2() throws Exception {
        MvcResult r = send(post("/v1/debit-card-applications").with(as(customer, false))
                .contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", key())
                .content("{\"accountNumber\":\"1234567890\",\"cardProductCode\":\"DEBIT_STANDARD\"}"));
        id = body(r).get("id").asString();
        etag = r.getResponse().getHeader("ETag");
    }
}
