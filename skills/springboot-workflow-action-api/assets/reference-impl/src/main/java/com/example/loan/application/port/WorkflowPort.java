package com.example.loan.application.port;

import java.util.Map;
import java.util.UUID;

/** What the application needs from the workflow engine. The Camunda adapter implements it. */
public interface WorkflowPort {

    void startLoanProcess(UUID applicationId, Map<String, Object> variables);

    void publishMessage(String messageName, UUID correlationKey, UUID messageId, Map<String, Object> variables);
}
