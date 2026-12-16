package com.example.merchant.application.port;

import java.util.Map;
import java.util.UUID;

/** What the application needs from the workflow engine. The Camunda adapter implements it. */
public interface WorkflowPort {

    /** Start the review process for a submitted onboarding. Must be safe to call twice (at-least-once relay). */
    void startOnboardingProcess(UUID onboardingId, Map<String, Object> variables);

    void publishMessage(String messageName, UUID correlationKey, UUID messageId, Map<String, Object> variables);
}
