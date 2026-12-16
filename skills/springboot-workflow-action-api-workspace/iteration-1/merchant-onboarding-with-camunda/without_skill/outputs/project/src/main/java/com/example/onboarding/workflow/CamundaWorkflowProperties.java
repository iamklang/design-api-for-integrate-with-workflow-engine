package com.example.onboarding.workflow;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Message names must match the BPMN ({@code bpmn/merchant-onboarding.bpmn}).
 *
 * @param submittedMessage message that starts the process (message start event)
 * @param rejectedMessage  message correlated to the running instance by applicationId
 * @param messageTtl       how long Camunda buffers a message that cannot be correlated yet
 */
@ConfigurationProperties("onboarding.workflow")
public record CamundaWorkflowProperties(
        @DefaultValue("merchant-onboarding-submitted") String submittedMessage,
        @DefaultValue("merchant-onboarding-rejected") String rejectedMessage,
        @DefaultValue("PT1H") Duration messageTtl
) {
}
