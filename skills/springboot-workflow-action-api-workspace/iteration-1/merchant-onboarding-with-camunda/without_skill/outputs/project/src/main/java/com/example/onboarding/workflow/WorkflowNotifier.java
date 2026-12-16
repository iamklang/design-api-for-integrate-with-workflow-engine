package com.example.onboarding.workflow;

import com.example.onboarding.domain.OnboardingRejected;
import com.example.onboarding.domain.OnboardingSubmitted;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Runs asynchronously after the business transaction commits. Spring Modulith's event publication
 * registry stores each event in the same transaction as the state change; if the call to Camunda throws,
 * the publication stays incomplete and is resubmitted (on restart, or by an operator/scheduler).
 */
@Component
public class WorkflowNotifier {

    private final WorkflowGateway gateway;

    public WorkflowNotifier(WorkflowGateway gateway) {
        this.gateway = gateway;
    }

    @ApplicationModuleListener
    public void on(OnboardingSubmitted event) {
        gateway.applicationSubmitted(event);
    }

    @ApplicationModuleListener
    public void on(OnboardingRejected event) {
        gateway.applicationRejected(event);
    }
}
