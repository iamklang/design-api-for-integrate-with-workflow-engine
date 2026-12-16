package com.example.loan.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoanApplicationTest {

    private final LoanApplication app = LoanApplication.open(UUID.randomUUID(), "alice");

    @Test
    void walksTheHappyPath() {
        app.submitPersonalInfo("Alice", LocalDate.of(1990, 1, 1));
        app.submitIncome(new BigDecimal("55000"), "ACME");
        app.submitDocuments(List.of("doc-1"));
        app.confirm(Instant.EPOCH);
        assertThat(app.getStatus()).isEqualTo(LoanStatus.CONFIRMED);
        assertThat(app.availableActions()).isEmpty();
    }

    @Test
    void rejectsSkippingAStep() {
        assertThatThrownBy(() -> app.submitIncome(BigDecimal.ONE, "ACME"))
                .isInstanceOf(ActionNotAllowedException.class)
                .hasMessage("Action SUBMIT_INCOME is not allowed when status is DRAFT");
        assertThat(app.getStatus()).isEqualTo(LoanStatus.DRAFT);
    }

    @Test
    void allowsResubmittingTheCurrentStep() {
        app.submitPersonalInfo("Alice", LocalDate.of(1990, 1, 1));
        app.submitPersonalInfo("Alice B.", LocalDate.of(1990, 1, 1));
        assertThat(app.getFullName()).isEqualTo("Alice B.");
        assertThat(app.availableActions()).containsExactlyInAnyOrder(
                ActionType.SUBMIT_PERSONAL_INFO, ActionType.SUBMIT_INCOME, ActionType.CANCEL);
    }

    @Test
    void cancelledIsTerminal() {
        app.cancel("changed my mind");
        assertThat(app.availableActions()).isEmpty();
        assertThatThrownBy(() -> app.cancel("again")).isInstanceOf(ActionNotAllowedException.class);
    }
}
