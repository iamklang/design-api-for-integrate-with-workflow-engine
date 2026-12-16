package com.example.onboarding.workflow;

import com.example.onboarding.domain.OnboardingSubmitted;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.modulith.events.CompletedEventPublications;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Duration;
import java.util.UUID;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Camunda being down must not fail or roll back the merchant's SUBMIT: the state change commits, the event
 * stays in the publication registry as incomplete, and is delivered when resubmitted.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class WorkflowOutboxIntegrationTest {

    static final String BASE = "/api/onboarding-applications";
    static final RequestPostProcessor MERCHANT = user("merchant-outbox").roles("MERCHANT");

    @Autowired
    MockMvc mvc;

    @Autowired
    IncompleteEventPublications incompletePublications;

    @Autowired
    CompletedEventPublications completedPublications;

    @MockitoBean
    WorkflowGateway workflowGateway;

    @Test
    void submitSucceedsWhenCamundaIsDownAndEventIsDeliveredOnResubmission() throws Exception {
        doThrow(new IllegalStateException("Camunda unavailable"))
                .when(workflowGateway).applicationSubmitted(any());

        String id = submittedApplication();
        UUID applicationId = UUID.fromString(id);
        Predicate<EventPublication> forThisApplication = p ->
                p.getEvent() instanceof OnboardingSubmitted e && e.applicationId().equals(applicationId);

        // API outcome is independent of Camunda availability
        mvc.perform(get(BASE + "/" + id).with(MERCHANT)).andExpect(jsonPath("$.status").value("SUBMITTED"));
        verify(workflowGateway, timeout(5_000)).applicationSubmitted(any());
        assertThat(completedPublications.findAll()).noneMatch(forThisApplication);

        // Camunda is back: resubmit outstanding publications (what republish-on-restart or an ops job does)
        doNothing().when(workflowGateway).applicationSubmitted(any());
        incompletePublications.resubmitIncompletePublications(forThisApplication);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(completedPublications.findAll()).anyMatch(forThisApplication));
    }

    private String submittedApplication() throws Exception {
        String body = mvc.perform(post(BASE).with(MERCHANT)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        for (String json : new String[] {
                "{\"action\":\"BUSINESS_INFO\",\"businessName\":\"Outbox Shop\",\"registrationNumber\":\"0105551234567\"}",
                "{\"action\":\"BANK_ACCOUNT\",\"bankCode\":\"002\",\"accountNumber\":\"123456789012\"}",
                "{\"action\":\"KYC_DOCUMENTS\",\"documentIds\":[\"doc-1\"]}",
                "{\"action\":\"SUBMIT\",\"termsAccepted\":true}"}) {
            mvc.perform(post(BASE + "/" + id + "/actions").with(MERCHANT)
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isOk());
        }
        return id;
    }
}
