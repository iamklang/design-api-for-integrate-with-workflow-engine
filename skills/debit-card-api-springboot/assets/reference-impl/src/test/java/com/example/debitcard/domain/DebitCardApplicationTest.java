package com.example.debitcard.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DebitCardApplicationTest {

    static final Instant T0 = Instant.parse("2026-12-16T09:00:00Z");
    static final Evidence EV = new Evidence("MOBILE_APP", "cust-001", "key-00000001");
    static final DocumentAcceptance DOC = new DocumentAcceptance("MC-DEBIT-STANDARD", "2026.03", "a".repeat(64));

    static DebitCardApplication draft() {
        return DebitCardApplication.open(UUID.randomUUID(), "cust-001", "1234567890", "DEBIT_STANDARD", T0, Duration.ofDays(30));
    }

    static DebitCardApplication atPdpa() {
        DebitCardApplication a = draft();
        a.recordRiskCheck(RiskLevel.LOW, "RISK-1", T0, EV);
        a.acceptMarketConduct(DOC, T0, EV);
        a.acceptPdpaConsent(DOC, List.of(new ConsentPurpose("CARD_ISSUANCE", true)), T0, EV);
        return a;
    }

    @Test
    void opensAsDraftWithMaskedAccountAndFixedExpiry() {
        DebitCardApplication a = draft();
        assertThat(a.getStatus()).isEqualTo(ApplicationStatus.DRAFT);
        assertThat(a.getAccountNumberMasked()).isEqualTo("******7890");
        assertThat(a.getExpiresAt()).isEqualTo(T0.plus(Duration.ofDays(30)));
    }

    @Test
    void highRiskRejectsAndClearsExpiry() {
        DebitCardApplication a = draft();
        a.recordRiskCheck(RiskLevel.HIGH, "RISK-1", T0, EV);
        assertThat(a.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(a.getRejectionReason()).isEqualTo(RejectionReason.HIGH_RISK);
        assertThat(a.getCompletedSteps()).isEqualTo(1);
        assertThat(a.getExpiresAt()).isNull();
    }

    @Test
    void stepsCannotBeSkippedOrRepeated() {
        DebitCardApplication a = draft();
        assertThatThrownBy(() -> a.confirm(T0, EV)).isInstanceOf(ActionNotAllowedException.class);
        a.recordRiskCheck(RiskLevel.LOW, "RISK-1", T0, EV);
        assertThatThrownBy(() -> a.recordRiskCheck(RiskLevel.LOW, "RISK-1", T0, EV)).isInstanceOf(ActionNotAllowedException.class);
    }

    @Test
    void dopaMismatchUsesAnAttemptAndTheThirdRejects() {
        DebitCardApplication a = atPdpa();
        a.recordDopaCheck(DopaResult.NOT_MATCHED, "x-xxxx-xxxxx-45-8", null, T0, EV);
        assertThat(a.getStatus()).isEqualTo(ApplicationStatus.PDPA_CONSENT_ACCEPTED);
        assertThat(a.getDopaAttemptsRemaining()).isEqualTo(2);
        a.recordDopaCheck(DopaResult.NOT_MATCHED, "x-xxxx-xxxxx-45-8", null, T0, EV);
        a.recordDopaCheck(DopaResult.NOT_MATCHED, "x-xxxx-xxxxx-45-8", null, T0, EV);
        assertThat(a.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(a.getRejectionReason()).isEqualTo(RejectionReason.DOPA_ATTEMPTS_EXCEEDED);
        assertThat(a.getCompletedSteps()).isEqualTo(3);
    }

    @Test
    void matchKeepsRemainingAttemptsAndConfirmCompletesAllSteps() {
        DebitCardApplication a = atPdpa();
        a.recordDopaCheck(DopaResult.NOT_MATCHED, "m", null, T0, EV);
        a.recordDopaCheck(DopaResult.MATCHED, "m", "REF-1", T0, EV);
        assertThat(a.getDopaAttemptsRemaining()).isEqualTo(2);
        a.confirm(T0, EV);
        assertThat(a.getStatus()).isEqualTo(ApplicationStatus.CONFIRMED);
        assertThat(a.getCompletedSteps()).isEqualTo(DebitCardApplication.TOTAL_STEPS);
        assertThat(a.getConfirmationEvidence()).isEqualTo(EV);
    }

    @Test
    void expiresOnlyWhenDueAndNotFinal() {
        DebitCardApplication a = draft();
        assertThat(a.expireIfDue(T0.plus(Duration.ofDays(30)).minusMillis(1))).isFalse();
        assertThat(a.expireIfDue(T0.plus(Duration.ofDays(30)))).isTrue();
        assertThat(a.getStatus()).isEqualTo(ApplicationStatus.EXPIRED);
        assertThat(a.getExpiresAt()).isNull();
        assertThat(ActionType.allowedIn(ApplicationStatus.EXPIRED)).isEmpty();

        DebitCardApplication c = draft();
        c.cancel("no", T0);
        assertThat(c.expireIfDue(T0.plus(Duration.ofDays(60)))).isFalse();
    }

    @Test
    void allowedActionsComeFromTheTableNextStepFirstCancelLast() {
        assertThat(ActionType.allowedIn(ApplicationStatus.RISK_CHECKED))
                .containsExactly(ActionType.ACCEPT_MARKET_CONDUCT, ActionType.CANCEL);
        for (ApplicationStatus s : ApplicationStatus.values()) {
            assertThat(ActionType.allowedIn(s).isEmpty()).isEqualTo(s.isFinal());
        }
    }
}
