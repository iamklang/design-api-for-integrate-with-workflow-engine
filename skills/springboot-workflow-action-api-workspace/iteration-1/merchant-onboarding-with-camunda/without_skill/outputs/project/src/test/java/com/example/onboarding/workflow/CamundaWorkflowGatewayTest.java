package com.example.onboarding.workflow;

import com.example.onboarding.domain.OnboardingRejected;
import com.example.onboarding.domain.OnboardingSubmitted;
import io.camunda.client.CamundaClient;
import io.camunda.client.api.CamundaFuture;
import io.camunda.client.api.command.ClientHttpException;
import io.camunda.client.api.command.ClientStatusException;
import io.camunda.client.api.command.PublishMessageCommandStep1;
import io.camunda.client.api.command.PublishMessageCommandStep1.PublishMessageCommandStep2;
import io.camunda.client.api.command.PublishMessageCommandStep1.PublishMessageCommandStep3;
import io.camunda.client.api.response.PublishMessageResponse;
import io.grpc.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CamundaWorkflowGatewayTest {

    static final UUID APP_ID = UUID.fromString("11111111-2222-3333-4444-555555555555");
    static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    CamundaClient client = mock(CamundaClient.class);
    PublishMessageCommandStep1 step1 = mock(PublishMessageCommandStep1.class);
    PublishMessageCommandStep2 step2 = mock(PublishMessageCommandStep2.class);
    PublishMessageCommandStep3 step3 = mock(PublishMessageCommandStep3.class);
    @SuppressWarnings("unchecked")
    CamundaFuture<PublishMessageResponse> future = mock(CamundaFuture.class);

    CamundaWorkflowGateway gateway = new CamundaWorkflowGateway(client,
            new CamundaWorkflowProperties("merchant-onboarding-submitted", "merchant-onboarding-rejected", Duration.ofMinutes(30)));

    @BeforeEach
    void wireFluentApi() {
        when(client.newPublishMessageCommand()).thenReturn(step1);
        when(step1.messageName(anyString())).thenReturn(step2);
        when(step2.correlationKey(anyString())).thenReturn(step3);
        when(step3.messageId(anyString())).thenReturn(step3);
        when(step3.timeToLive(any())).thenReturn(step3);
        when(step3.variables(anyMap())).thenReturn(step3);
        when(step3.send()).thenReturn(future);
    }

    @Test
    @SuppressWarnings("unchecked")
    void submitPublishesStartMessageCorrelatedByApplicationId() {
        gateway.applicationSubmitted(new OnboardingSubmitted(APP_ID, "merchant-a", NOW));

        verify(step1).messageName("merchant-onboarding-submitted");
        verify(step2).correlationKey(APP_ID.toString());
        verify(step3).messageId("submitted-" + APP_ID);
        verify(step3).timeToLive(Duration.ofMinutes(30));
        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.forClass(Map.class);
        verify(step3).variables(variables.capture());
        assertThat(variables.getValue()).containsOnly(
                Map.entry("applicationId", APP_ID.toString()),
                Map.entry("merchantId", "merchant-a"),
                Map.entry("submittedAt", NOW.toString()));
        verify(future).join();
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectPublishesRejectMessageWithReason() {
        gateway.applicationRejected(new OnboardingRejected(APP_ID, "merchant-a", "reviewer-1", "Docs expired", NOW));

        verify(step1).messageName("merchant-onboarding-rejected");
        verify(step2).correlationKey(APP_ID.toString());
        verify(step3).messageId("rejected-" + APP_ID);
        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.forClass(Map.class);
        verify(step3).variables(variables.capture());
        assertThat(variables.getValue()).containsOnly(
                Map.entry("rejectedBy", "reviewer-1"),
                Map.entry("rejectReason", "Docs expired"),
                Map.entry("rejectedAt", NOW.toString()));
        verify(future).join();
    }

    @Test
    void duplicateMessageOverRestIsTreatedAsDelivered() {
        when(future.join()).thenThrow(new ClientHttpException(409, "Conflict"));

        assertThatCode(() -> gateway.applicationSubmitted(new OnboardingSubmitted(APP_ID, "merchant-a", NOW)))
                .doesNotThrowAnyException();
    }

    @Test
    void duplicateMessageOverGrpcIsTreatedAsDelivered() {
        when(future.join()).thenThrow(new CompletionException(
                new ClientStatusException(Status.ALREADY_EXISTS, null)));

        assertThatCode(() -> gateway.applicationRejected(
                new OnboardingRejected(APP_ID, "merchant-a", "reviewer-1", "x", NOW)))
                .doesNotThrowAnyException();
    }

    @Test
    void otherFailuresPropagateSoTheEventIsRetried() {
        when(future.join()).thenThrow(new ClientHttpException(503, "Service Unavailable"));

        assertThatThrownBy(() -> gateway.applicationSubmitted(new OnboardingSubmitted(APP_ID, "merchant-a", NOW)))
                .isInstanceOf(ClientHttpException.class);
    }

    @Test
    void grpcUnavailableIsNotADuplicate() {
        assertThat(CamundaWorkflowGateway.isDuplicate(new ClientStatusException(Status.UNAVAILABLE, null))).isFalse();
        assertThat(CamundaWorkflowGateway.isDuplicate(new RuntimeException("boom"))).isFalse();
    }
}
