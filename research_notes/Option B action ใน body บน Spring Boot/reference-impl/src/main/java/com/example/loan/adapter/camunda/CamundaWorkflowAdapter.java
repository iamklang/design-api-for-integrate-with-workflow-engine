package com.example.loan.adapter.camunda;

import com.example.loan.application.port.WorkflowPort;
import io.camunda.client.CamundaClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "camunda.client.enabled", havingValue = "true", matchIfMissing = true)
class CamundaWorkflowAdapter implements WorkflowPort {

    static final String PROCESS_ID = "loan-application";

    private final CamundaClient client;

    CamundaWorkflowAdapter(CamundaClient client) {
        this.client = client;
    }

    @Override
    public void startLoanProcess(UUID applicationId, Map<String, Object> variables) {
        client.newCreateInstanceCommand()
                .bpmnProcessId(PROCESS_ID)
                .latestVersion()
                .businessId(applicationId.toString())
                .variables(variables)
                .requestTimeout(Duration.ofSeconds(10))
                .send()
                .join();
    }

    @Override
    public void publishMessage(String messageName, UUID correlationKey, UUID messageId, Map<String, Object> variables) {
        client.newPublishMessageCommand()
                .messageName(messageName)
                .correlationKey(correlationKey.toString())
                .messageId(messageId.toString())       // duplicate publish is rejected while the first is buffered
                .timeToLive(Duration.ofHours(1))       // buffered if the process is not yet waiting
                .variables(variables)
                .requestTimeout(Duration.ofSeconds(10))
                .send()
                .join();
    }
}
