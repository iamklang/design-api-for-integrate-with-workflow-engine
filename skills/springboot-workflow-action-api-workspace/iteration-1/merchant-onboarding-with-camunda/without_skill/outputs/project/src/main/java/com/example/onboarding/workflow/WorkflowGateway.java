package com.example.onboarding.workflow;

import com.example.onboarding.domain.OnboardingRejected;
import com.example.onboarding.domain.OnboardingSubmitted;

/**
 * Port to the workflow engine. Implementations must be idempotent: the outbox may deliver the same
 * event more than once (e.g. crash after Camunda accepted the message but before the publication was
 * marked completed).
 */
public interface WorkflowGateway {

    void applicationSubmitted(OnboardingSubmitted event);

    void applicationRejected(OnboardingRejected event);
}
