package com.example.loan.adapter.camunda;

import com.example.loan.application.port.WorkflowPort;
import com.example.loan.domain.ActionAccepted;
import com.example.loan.domain.LoanApplicationOpened;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Runs after the business transaction commits (transactional outbox via the Spring Modulith publication log).
 * If Camunda is down the listener throws, the publication stays incomplete and can be resubmitted.
 */
@Component
class WorkflowEventRelay {

    static final String MSG_CONFIRMED = "loan-application-confirmed";
    static final String MSG_CANCELLED = "loan-application-cancelled";

    private final WorkflowPort workflow;

    WorkflowEventRelay(WorkflowPort workflow) {
        this.workflow = workflow;
    }

    @ApplicationModuleListener
    void on(LoanApplicationOpened event) {
        workflow.startLoanProcess(event.applicationId(), Map.of(
                "applicationId", event.applicationId().toString(),
                "applicantId", event.applicantId()));
    }

    @ApplicationModuleListener
    void on(ActionAccepted event) {
        if (!event.action().notifiesWorkflow()) {
            return;
        }
        String message = switch (event.action()) {
            case CONFIRM -> MSG_CONFIRMED;
            case CANCEL -> MSG_CANCELLED;
            default -> throw new IllegalStateException("No message for " + event.action());
        };
        workflow.publishMessage(message, event.applicationId(), event.eventId(), event.workflowVariables());
    }
}
