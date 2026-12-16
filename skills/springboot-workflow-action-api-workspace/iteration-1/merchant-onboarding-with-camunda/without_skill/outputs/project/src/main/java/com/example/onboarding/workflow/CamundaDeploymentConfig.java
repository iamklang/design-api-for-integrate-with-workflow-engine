package com.example.onboarding.workflow;

import io.camunda.client.annotation.Deployment;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;

/** Deploys the BPMN on startup when the Camunda client is enabled. */
@Configuration
@ConditionalOnProperty(name = "camunda.client.enabled", havingValue = "true", matchIfMissing = true)
@Deployment(resources = "classpath:bpmn/merchant-onboarding.bpmn")
public class CamundaDeploymentConfig {
}
