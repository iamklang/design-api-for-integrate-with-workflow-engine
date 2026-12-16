package com.example.merchant.adapter.camunda;

import io.camunda.client.api.command.ClientStatusException;
import io.camunda.client.api.command.ProblemException;
import io.grpc.Status;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletionException;

import static org.assertj.core.api.Assertions.assertThat;

/** No broker here: only the "duplicate start counts as success" decision is tested. */
class CamundaWorkflowAdapterTest {

    @Test
    void grpcAlreadyExistsIsTreatedAsDuplicateStart() {
        assertThat(CamundaWorkflowAdapter.isAlreadyExists(new ClientStatusException(Status.ALREADY_EXISTS, null))).isTrue();
        assertThat(CamundaWorkflowAdapter.isAlreadyExists(
                new CompletionException(new ClientStatusException(Status.ALREADY_EXISTS, null)))).isTrue();
    }

    @Test
    void rest409IsTreatedAsDuplicateStart() {
        assertThat(CamundaWorkflowAdapter.isAlreadyExists(new ProblemException(409, "Conflict", null))).isTrue();
    }

    @Test
    void otherFailuresAreNot() {
        assertThat(CamundaWorkflowAdapter.isAlreadyExists(new ClientStatusException(Status.UNAVAILABLE, null))).isFalse();
        assertThat(CamundaWorkflowAdapter.isAlreadyExists(new ProblemException(503, "Unavailable", null))).isFalse();
        assertThat(CamundaWorkflowAdapter.isAlreadyExists(new IllegalStateException("boom"))).isFalse();
    }
}
