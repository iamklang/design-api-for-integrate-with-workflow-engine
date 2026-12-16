package com.example.onboarding.workflow;

import com.example.onboarding.domain.OnboardingRejected;
import com.example.onboarding.domain.OnboardingSubmitted;
import io.camunda.client.CamundaClient;
import io.camunda.client.api.command.ClientHttpException;
import io.camunda.client.api.command.ClientStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * Notifies Camunda 8 by publishing messages.
 * <ul>
 *   <li>SUBMIT → message {@code merchant-onboarding-submitted} (starts the process via message start event)</li>
 *   <li>REJECT → message {@code merchant-onboarding-rejected} (interrupts the review of that instance)</li>
 * </ul>
 * Both use {@code correlationKey = applicationId} and a deterministic {@code messageId}, so a redelivered
 * event is rejected by Camunda as a duplicate (treated here as success) instead of starting a second instance.
 * Only ids go into process variables; business/bank data stay in this service.
 */
@Component
@ConditionalOnProperty(name = "camunda.client.enabled", havingValue = "true", matchIfMissing = true)
public class CamundaWorkflowGateway implements WorkflowGateway {

    private static final Logger log = LoggerFactory.getLogger(CamundaWorkflowGateway.class);

    private final CamundaClient client;
    private final CamundaWorkflowProperties properties;

    public CamundaWorkflowGateway(CamundaClient client, CamundaWorkflowProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    @Override
    public void applicationSubmitted(OnboardingSubmitted event) {
        publish(properties.submittedMessage(), event.applicationId(), "submitted-" + event.applicationId(),
                Map.of("applicationId", event.applicationId().toString(),
                        "merchantId", event.merchantId(),
                        "submittedAt", event.submittedAt().toString()));
    }

    @Override
    public void applicationRejected(OnboardingRejected event) {
        publish(properties.rejectedMessage(), event.applicationId(), "rejected-" + event.applicationId(),
                Map.of("rejectedBy", event.rejectedBy(),
                        "rejectReason", event.reason(),
                        "rejectedAt", event.rejectedAt().toString()));
    }

    private void publish(String messageName, UUID applicationId, String messageId, Map<String, Object> variables) {
        try {
            client.newPublishMessageCommand()
                    .messageName(messageName)
                    .correlationKey(applicationId.toString())
                    .messageId(messageId)
                    .timeToLive(properties.messageTtl())
                    .variables(variables)
                    .send()
                    .join();
            log.info("Published Camunda message {} for application {}", messageName, applicationId);
        } catch (RuntimeException ex) {
            if (isDuplicate(ex)) {
                log.info("Camunda message {} ({}) already published; treating as delivered", messageName, messageId);
                return;
            }
            throw ex; // leaves the event publication incomplete so it is retried
        }
    }

    static boolean isDuplicate(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof ClientHttpException http && http.code() == 409) {
                return true;
            }
            if (t instanceof ClientStatusException grpc
                    && grpc.getStatusCode() == io.grpc.Status.Code.ALREADY_EXISTS) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }
}
