package com.example.merchant.adapter.camunda;

import com.example.merchant.application.port.WorkflowPort;
import io.camunda.client.CamundaClient;
import io.camunda.client.api.command.ClientHttpException;
import io.camunda.client.api.command.ClientStatusException;
import io.grpc.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * Only ever called from WorkflowEventRelay, i.e. after the business transaction committed.
 * Tests run with camunda.client.enabled=false, so this bean (and the CamundaClient) is not created.
 */
@Component
@ConditionalOnProperty(name = "camunda.client.enabled", havingValue = "true", matchIfMissing = true)
class CamundaWorkflowAdapter implements WorkflowPort {

    private static final Logger log = LoggerFactory.getLogger(CamundaWorkflowAdapter.class);

    static final String PROCESS_ID = "merchant-onboarding";

    private final CamundaClient client;

    CamundaWorkflowAdapter(CamundaClient client) {
        this.client = client;
    }

    @Override
    public void startOnboardingProcess(UUID onboardingId, Map<String, Object> variables) {
        try {
            client.newCreateInstanceCommand()
                    .bpmnProcessId(PROCESS_ID)
                    .latestVersion()
                    .businessId(onboardingId.toString())   // needs business-ID uniqueness enabled on the cluster
                    .variables(variables)
                    .requestTimeout(Duration.ofSeconds(10))
                    .send()
                    .join();
        } catch (RuntimeException e) {
            if (isAlreadyExists(e)) {
                // the relay is at-least-once: a redelivered SUBMIT event finds the instance already running
                log.info("Process for onboarding {} already exists, treating as success", onboardingId);
                return;
            }
            throw e; // publication stays incomplete -> resubmitted later
        }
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

    /** gRPC transport reports ALREADY_EXISTS, the REST transport HTTP 409. */
    static boolean isAlreadyExists(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ClientStatusException cse && cse.getStatusCode() == Status.Code.ALREADY_EXISTS) {
                return true;
            }
            if (t instanceof ClientHttpException http && http.code() == 409) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }
}
