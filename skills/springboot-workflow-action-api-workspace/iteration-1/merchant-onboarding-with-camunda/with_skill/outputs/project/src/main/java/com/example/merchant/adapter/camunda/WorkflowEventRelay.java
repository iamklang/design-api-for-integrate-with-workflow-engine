package com.example.merchant.adapter.camunda;

import com.example.merchant.application.port.WorkflowPort;
import com.example.merchant.domain.ActionAccepted;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Runs after the business transaction commits (transactional outbox via the Spring Modulith publication log).
 * If Camunda is down the listener throws, the publication stays incomplete and can be resubmitted.
 *
 * SUBMIT  -> start process "merchant-onboarding" (businessId = onboarding id)
 * REJECT  -> message "merchant-onboarding-rejected", correlationKey = onboarding id, messageId = event id
 */
@Component
class WorkflowEventRelay {

    static final String MSG_REJECTED = "merchant-onboarding-rejected";

    private final WorkflowPort workflow;

    WorkflowEventRelay(WorkflowPort workflow) {
        this.workflow = workflow;
    }

    @ApplicationModuleListener
    void on(ActionAccepted event) {
        if (!event.action().notifiesWorkflow()) {
            return;
        }
        switch (event.action()) {
            case SUBMIT -> workflow.startOnboardingProcess(event.onboardingId(), event.workflowVariables());
            case REJECT -> workflow.publishMessage(MSG_REJECTED, event.onboardingId(), event.eventId(),
                    event.workflowVariables());
            default -> throw new IllegalStateException("No workflow mapping for " + event.action());
        }
    }
}
