package com.example.onboarding.workflow;

import com.example.onboarding.domain.OnboardingRejected;
import com.example.onboarding.domain.OnboardingSubmitted;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class WorkflowNotifierTest {

    WorkflowGateway gateway = mock(WorkflowGateway.class);
    WorkflowNotifier notifier = new WorkflowNotifier(gateway);

    @Test
    void forwardsSubmittedEvent() {
        OnboardingSubmitted event = new OnboardingSubmitted(UUID.randomUUID(), "m", Instant.EPOCH);

        notifier.on(event);

        verify(gateway).applicationSubmitted(event);
        verifyNoMoreInteractions(gateway);
    }

    @Test
    void forwardsRejectedEvent() {
        OnboardingRejected event = new OnboardingRejected(UUID.randomUUID(), "m", "r", "reason", Instant.EPOCH);

        notifier.on(event);

        verify(gateway).applicationRejected(event);
        verifyNoMoreInteractions(gateway);
    }
}
