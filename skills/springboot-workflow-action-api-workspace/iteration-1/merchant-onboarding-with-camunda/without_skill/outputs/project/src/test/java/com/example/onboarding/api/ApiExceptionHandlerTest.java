package com.example.onboarding.api;

import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import static org.assertj.core.api.Assertions.assertThat;

class ApiExceptionHandlerTest {

    @Test
    void concurrentUpdateMapsTo409WithCode() {
        ProblemDetail problem = new ApiExceptionHandler()
                .concurrentUpdate(new ObjectOptimisticLockingFailureException("OnboardingApplication", "id"));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getProperties()).containsEntry("code", "CONCURRENT_UPDATE");
    }
}
