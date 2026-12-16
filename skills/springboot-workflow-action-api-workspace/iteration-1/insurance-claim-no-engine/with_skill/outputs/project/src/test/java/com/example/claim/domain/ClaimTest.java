package com.example.claim.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.example.claim.domain.ActionType.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClaimTest {

    private final Claim claim = Claim.open(UUID.randomUUID(), "carol");

    private void submit(String amount) {
        claim.submit("POL-1", LocalDate.of(2026, 1, 10), new BigDecimal(amount), Instant.EPOCH);
    }

    @Test
    void draftAllowsOnlyClaimantActions() {
        assertThat(claim.getStatus()).isEqualTo(ClaimStatus.DRAFT);
        assertThat(claim.availableActions()).containsExactly(SUBMIT_CLAIM, ADD_EVIDENCE);
    }

    @Test
    void walksToApproved() {
        claim.addEvidence(List.of("f-1"));
        submit("10000");
        assertThat(claim.availableActions()).containsExactly(SUBMIT_CLAIM, ADD_EVIDENCE, START_REVIEW);
        claim.startReview("adam", Instant.EPOCH);
        assertThat(claim.availableActions()).containsExactly(APPROVE, REJECT);
        claim.approve(new BigDecimal("10000"), "adam", Instant.EPOCH);
        assertThat(claim.getStatus()).isEqualTo(ClaimStatus.APPROVED);
        assertThat(claim.getDecidedBy()).isEqualTo("adam");
        assertThat(claim.availableActions()).isEmpty();
    }

    @Test
    void walksToRejected() {
        submit("10000");
        claim.startReview("adam", Instant.EPOCH);
        claim.reject("policy lapsed", "adam", Instant.EPOCH);
        assertThat(claim.getStatus()).isEqualTo(ClaimStatus.REJECTED);
        assertThat(claim.getRejectionReason()).isEqualTo("policy lapsed");
        assertThat(claim.availableActions()).isEmpty();
        assertThatThrownBy(() -> claim.approve(BigDecimal.ONE, "adam", Instant.EPOCH))
                .isInstanceOf(ActionNotAllowedException.class);
    }

    @Test
    void cannotReviewADraft() {
        assertThatThrownBy(() -> claim.startReview("adam", Instant.EPOCH))
                .isInstanceOf(ActionNotAllowedException.class)
                .hasMessage("Action START_REVIEW is not allowed when status is DRAFT");
        assertThat(claim.getStatus()).isEqualTo(ClaimStatus.DRAFT);
    }

    @Test
    void claimantCanCorrectAndAddEvidenceWhileSubmittedButNotUnderReview() {
        submit("10000");
        submit("12000");
        claim.addEvidence(List.of("f-1", "f-2"));
        claim.addEvidence(List.of("f-2", "f-3"));
        assertThat(claim.getStatus()).isEqualTo(ClaimStatus.SUBMITTED);
        assertThat(claim.getAmount()).isEqualByComparingTo("12000");
        assertThat(claim.getEvidenceFileIds()).containsExactly("f-1", "f-2", "f-3");
        claim.startReview("adam", Instant.EPOCH);
        assertThatThrownBy(() -> claim.addEvidence(List.of("f-4"))).isInstanceOf(ActionNotAllowedException.class);
        assertThatThrownBy(() -> submit("1")).isInstanceOf(ActionNotAllowedException.class);
    }

    @Test
    void approvedAmountCannotExceedClaimedAmount() {
        submit("10000");
        claim.startReview("adam", Instant.EPOCH);
        assertThatThrownBy(() -> claim.approve(new BigDecimal("10000.01"), "adam", Instant.EPOCH))
                .isInstanceOf(ClaimRuleViolationException.class)
                .hasMessage("must not exceed the claimed amount 10000.00")
                .extracting(e -> ((ClaimRuleViolationException) e).field()).isEqualTo("approvedAmount");
        assertThat(claim.getStatus()).isEqualTo(ClaimStatus.UNDER_REVIEW);
        claim.approve(new BigDecimal("8000"), "adam", Instant.EPOCH);
        assertThat(claim.getApprovedAmount()).isEqualByComparingTo("8000");
    }

    @Test
    void approveInWrongStatusIs409NotRuleViolation() {
        assertThatThrownBy(() -> claim.approve(new BigDecimal("1"), "adam", Instant.EPOCH))
                .isInstanceOf(ActionNotAllowedException.class);
    }
}
