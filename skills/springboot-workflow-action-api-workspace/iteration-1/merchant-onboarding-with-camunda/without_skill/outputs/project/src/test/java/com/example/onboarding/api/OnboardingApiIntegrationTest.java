package com.example.onboarding.api;

import com.example.onboarding.domain.OnboardingRejected;
import com.example.onboarding.domain.OnboardingSubmitted;
import com.example.onboarding.workflow.WorkflowGateway;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Full stack: HTTP → security → validation → service → JPA (H2) → outbox → WorkflowGateway (mocked). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OnboardingApiIntegrationTest {

    static final String BASE = "/api/onboarding-applications";
    static final RequestPostProcessor MERCHANT_A = user("merchant-a").roles("MERCHANT");
    static final RequestPostProcessor MERCHANT_B = user("merchant-b").roles("MERCHANT");
    static final RequestPostProcessor REVIEWER = user("reviewer-1").roles("REVIEWER");

    static final String BUSINESS_INFO = """
            {"action":"BUSINESS_INFO","businessName":"Shop A","registrationNumber":"0105551234567"}""";
    static final String BANK_ACCOUNT = """
            {"action":"BANK_ACCOUNT","bankCode":"014","accountNumber":"1234567890"}""";
    static final String KYC = """
            {"action":"KYC_DOCUMENTS","documentIds":["doc-1","doc-2"]}""";
    static final String SUBMIT = """
            {"action":"SUBMIT","termsAccepted":true}""";
    static final String WITHDRAW = """
            {"action":"WITHDRAW"}""";
    static final String REJECT = """
            {"action":"REJECT","reason":"Registration number does not match documents"}""";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    WorkflowGateway workflowGateway;

    // ------------------------------------------------------------------ helpers

    String open(RequestPostProcessor who) throws Exception {
        String body = mvc.perform(post(BASE).with(who))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    ResultActions act(String id, RequestPostProcessor who, String json) throws Exception {
        return mvc.perform(post(BASE + "/" + id + "/actions").with(who)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    String completeDraft() throws Exception {
        String id = open(MERCHANT_A);
        act(id, MERCHANT_A, BUSINESS_INFO).andExpect(status().isOk());
        act(id, MERCHANT_A, BANK_ACCOUNT).andExpect(status().isOk());
        act(id, MERCHANT_A, KYC).andExpect(status().isOk());
        return id;
    }

    String submitted() throws Exception {
        String id = completeDraft();
        act(id, MERCHANT_A, SUBMIT).andExpect(status().isOk());
        return id;
    }

    // ------------------------------------------------------------------ happy paths

    @Test
    void merchantOpensApplicationAsDraft() throws Exception {
        mvc.perform(post(BASE).with(MERCHANT_A))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString(BASE + "/")))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.merchantId").value("merchant-a"))
                .andExpect(jsonPath("$.completedSteps").isEmpty())
                .andExpect(jsonPath("$.allowedActions", containsInAnyOrder("BUSINESS_INFO", "WITHDRAW")));
    }

    @Test
    void fullFlowSubmitThenRejectNotifiesCamundaTwice() throws Exception {
        String id = open(MERCHANT_A);

        act(id, MERCHANT_A, BUSINESS_INFO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.businessInfo.businessName").value("Shop A"))
                .andExpect(jsonPath("$.completedSteps", containsInAnyOrder("BUSINESS_INFO")));
        act(id, MERCHANT_A, BANK_ACCOUNT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bankAccount.bankCode").value("014"))
                .andExpect(jsonPath("$.bankAccount.maskedAccountNumber").value("******7890"));
        act(id, MERCHANT_A, KYC)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kycDocumentIds", containsInAnyOrder("doc-1", "doc-2")))
                .andExpect(jsonPath("$.allowedActions", containsInAnyOrder(
                        "BUSINESS_INFO", "BANK_ACCOUNT", "KYC_DOCUMENTS", "SUBMIT", "WITHDRAW")));

        act(id, MERCHANT_A, SUBMIT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.submittedAt").isNotEmpty())
                .andExpect(jsonPath("$.allowedActions").isEmpty());

        ArgumentCaptor<OnboardingSubmitted> submitted = ArgumentCaptor.forClass(OnboardingSubmitted.class);
        verify(workflowGateway, timeout(5_000)).applicationSubmitted(submitted.capture());
        assertThat(submitted.getValue().applicationId()).isEqualTo(UUID.fromString(id));
        assertThat(submitted.getValue().merchantId()).isEqualTo("merchant-a");

        mvc.perform(get(BASE + "/" + id).with(REVIEWER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowedActions", containsInAnyOrder("REJECT")));

        act(id, REVIEWER, REJECT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejection.rejectedBy").value("reviewer-1"))
                .andExpect(jsonPath("$.rejection.reason").value("Registration number does not match documents"));

        ArgumentCaptor<OnboardingRejected> rejected = ArgumentCaptor.forClass(OnboardingRejected.class);
        verify(workflowGateway, timeout(5_000)).applicationRejected(rejected.capture());
        assertThat(rejected.getValue().applicationId()).isEqualTo(UUID.fromString(id));
        assertThat(rejected.getValue().rejectedBy()).isEqualTo("reviewer-1");
        assertThat(rejected.getValue().reason()).isEqualTo("Registration number does not match documents");
    }

    @Test
    void withdrawBeforeSubmitDoesNotNotifyCamunda() throws Exception {
        String id = completeDraft();

        act(id, MERCHANT_A, WITHDRAW)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.withdrawnAt").isNotEmpty());

        verify(workflowGateway, after(300).never()).applicationSubmitted(any());
        verify(workflowGateway, never()).applicationRejected(any());
    }

    @Test
    void ownerAndReviewerCanReadApplication() throws Exception {
        String id = open(MERCHANT_A);

        mvc.perform(get(BASE + "/" + id).with(MERCHANT_A)).andExpect(status().isOk());
        mvc.perform(get(BASE + "/" + id).with(REVIEWER)).andExpect(status().isOk())
                .andExpect(jsonPath("$.allowedActions").isEmpty());
    }

    // ------------------------------------------------------------------ validation (400)

    @Nested
    class Validation {

        @ParameterizedTest
        @ValueSource(strings = {"010555123456", "01055512345678", "01055512345AB", ""})
        void registrationNumberMustBe13Digits(String registrationNumber) throws Exception {
            String id = open(MERCHANT_A);

            act(id, MERCHANT_A, """
                    {"action":"BUSINESS_INFO","businessName":"Shop","registrationNumber":"%s"}""".formatted(registrationNumber))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        }

        @Test
        void businessNameIsRequired() throws Exception {
            String id = open(MERCHANT_A);

            act(id, MERCHANT_A, """
                    {"action":"BUSINESS_INFO","businessName":"  ","registrationNumber":"0105551234567"}""")
                    .andExpect(status().isBadRequest());
        }

        @ParameterizedTest
        @ValueSource(strings = {"123456789", "1234567890123", "12345678901a"})
        void accountNumberMustBe10To12Digits(String accountNumber) throws Exception {
            String id = open(MERCHANT_A);
            act(id, MERCHANT_A, BUSINESS_INFO).andExpect(status().isOk());

            act(id, MERCHANT_A, """
                    {"action":"BANK_ACCOUNT","bankCode":"014","accountNumber":"%s"}""".formatted(accountNumber))
                    .andExpect(status().isBadRequest());
        }

        @ParameterizedTest
        @ValueSource(strings = {"1234567890", "12345678901", "123456789012"})
        void accountNumberOf10To12DigitsIsAccepted(String accountNumber) throws Exception {
            String id = open(MERCHANT_A);
            act(id, MERCHANT_A, BUSINESS_INFO).andExpect(status().isOk());

            act(id, MERCHANT_A, """
                    {"action":"BANK_ACCOUNT","bankCode":"014","accountNumber":"%s"}""".formatted(accountNumber))
                    .andExpect(status().isOk());
        }

        @Test
        void bankCodeIsRequired() throws Exception {
            String id = open(MERCHANT_A);
            act(id, MERCHANT_A, BUSINESS_INFO).andExpect(status().isOk());

            act(id, MERCHANT_A, """
                    {"action":"BANK_ACCOUNT","accountNumber":"1234567890"}""")
                    .andExpect(status().isBadRequest());
        }

        @ParameterizedTest
        @ValueSource(strings = {"{\"action\":\"KYC_DOCUMENTS\",\"documentIds\":[]}",
                "{\"action\":\"KYC_DOCUMENTS\"}",
                "{\"action\":\"KYC_DOCUMENTS\",\"documentIds\":[\" \"]}"})
        void atLeastOneKycDocumentIsRequired(String json) throws Exception {
            String id = open(MERCHANT_A);
            act(id, MERCHANT_A, BUSINESS_INFO).andExpect(status().isOk());
            act(id, MERCHANT_A, BANK_ACCOUNT).andExpect(status().isOk());

            act(id, MERCHANT_A, json).andExpect(status().isBadRequest());
        }

        @ParameterizedTest
        @ValueSource(strings = {"{\"action\":\"SUBMIT\",\"termsAccepted\":false}", "{\"action\":\"SUBMIT\"}"})
        void submitRequiresAcceptedTerms(String json) throws Exception {
            String id = completeDraft();

            act(id, MERCHANT_A, json).andExpect(status().isBadRequest());

            mvc.perform(get(BASE + "/" + id).with(MERCHANT_A)).andExpect(jsonPath("$.status").value("DRAFT"));
            verify(workflowGateway, after(300).never()).applicationSubmitted(any());
        }

        @ParameterizedTest
        @ValueSource(strings = {"{\"action\":\"REJECT\"}", "{\"action\":\"REJECT\",\"reason\":\"  \"}"})
        void rejectRequiresReason(String json) throws Exception {
            String id = submitted();

            act(id, REVIEWER, json).andExpect(status().isBadRequest());
        }

        @ParameterizedTest
        @ValueSource(strings = {"{\"action\":\"APPROVE\"}", "{\"businessName\":\"Shop\"}", "not-json"})
        void unknownOrMissingActionIsBadRequest(String json) throws Exception {
            String id = open(MERCHANT_A);

            act(id, MERCHANT_A, json).andExpect(status().isBadRequest());
        }
    }

    // ------------------------------------------------------------------ authorization (401/403/404)

    @Nested
    class Authorization {

        @Test
        void anonymousIsUnauthorized() throws Exception {
            mvc.perform(post(BASE)).andExpect(status().isUnauthorized());
        }

        @Test
        void reviewerCannotOpenApplication() throws Exception {
            mvc.perform(post(BASE).with(REVIEWER)).andExpect(status().isForbidden());
        }

        @Test
        void userWithoutWorkflowRoleIsForbidden() throws Exception {
            String id = open(MERCHANT_A);

            mvc.perform(get(BASE + "/" + id).with(user("someone").roles("USER"))).andExpect(status().isForbidden());
        }

        @Test
        void reviewerCannotPerformMerchantSteps() throws Exception {
            String id = open(MERCHANT_A);

            act(id, REVIEWER, BUSINESS_INFO)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ACTION_FORBIDDEN"));
        }

        @Test
        void merchantCannotReject() throws Exception {
            String id = submitted();

            act(id, MERCHANT_A, REJECT)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ACTION_FORBIDDEN"));
        }

        @Test
        void merchantCannotSeeOrChangeAnotherMerchantsApplication() throws Exception {
            String id = open(MERCHANT_A);

            mvc.perform(get(BASE + "/" + id).with(MERCHANT_B)).andExpect(status().isNotFound());
            act(id, MERCHANT_B, BUSINESS_INFO)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("APPLICATION_NOT_FOUND"));
            act(id, MERCHANT_B, WITHDRAW).andExpect(status().isNotFound());
        }

        @Test
        void unknownApplicationIsNotFound() throws Exception {
            act(UUID.randomUUID().toString(), MERCHANT_A, BUSINESS_INFO).andExpect(status().isNotFound());
        }
    }

    // ------------------------------------------------------------------ state rules (409)

    @Nested
    class StateRules {

        @Test
        void stepsMustFollowOrder() throws Exception {
            String id = open(MERCHANT_A);

            act(id, MERCHANT_A, BANK_ACCOUNT)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STEP_OUT_OF_ORDER"));
        }

        @Test
        void incompleteApplicationCannotBeSubmitted() throws Exception {
            String id = open(MERCHANT_A);
            act(id, MERCHANT_A, BUSINESS_INFO).andExpect(status().isOk());

            act(id, MERCHANT_A, SUBMIT)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("APPLICATION_INCOMPLETE"));
            verify(workflowGateway, after(300).never()).applicationSubmitted(any());
        }

        @Test
        void cannotWithdrawAfterSubmit() throws Exception {
            String id = submitted();

            act(id, MERCHANT_A, WITHDRAW)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        }

        @Test
        void cannotChangeDataAfterSubmit() throws Exception {
            String id = submitted();

            act(id, MERCHANT_A, BUSINESS_INFO).andExpect(status().isConflict());
        }

        @Test
        void cannotSubmitTwiceAndCamundaIsNotifiedOnce() throws Exception {
            String id = submitted();

            act(id, MERCHANT_A, SUBMIT).andExpect(status().isConflict());

            verify(workflowGateway, after(300).times(1)).applicationSubmitted(any());
        }

        @Test
        void cannotRejectDraft() throws Exception {
            String id = completeDraft();

            act(id, REVIEWER, REJECT).andExpect(status().isConflict());
            verify(workflowGateway, after(300).never()).applicationRejected(any());
        }

        @Test
        void cannotRejectTwice() throws Exception {
            String id = submitted();
            act(id, REVIEWER, REJECT).andExpect(status().isOk());

            act(id, REVIEWER, REJECT).andExpect(status().isConflict());
        }

        @Test
        void withdrawnApplicationAcceptsNoMoreActions() throws Exception {
            String id = open(MERCHANT_A);
            act(id, MERCHANT_A, WITHDRAW).andExpect(status().isOk());

            act(id, MERCHANT_A, BUSINESS_INFO).andExpect(status().isConflict());
            act(id, MERCHANT_A, WITHDRAW).andExpect(status().isConflict());
            act(id, REVIEWER, REJECT).andExpect(status().isConflict());
        }
    }
}
