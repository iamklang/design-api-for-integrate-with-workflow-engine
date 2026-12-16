package com.example.claims.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClaimTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");

    private Claim underReview(String amount) {
        Claim claim = Claim.newDraft("u1", NOW);
        claim.submit("POL-1", LocalDate.of(2026, 11, 1), new BigDecimal(amount), NOW);
        claim.startReview("adj-1", NOW);
        return claim;
    }

    @Test
    void approveUpToClaimedAmount() {
        Claim claim = underReview("1000.00");

        claim.approve(new BigDecimal("1000.00"), "adj-1", NOW);

        assertThat(claim.getStatus()).isEqualTo(ClaimStatus.APPROVED);
        assertThat(claim.getApprovedAmount()).isEqualByComparingTo("1000");
    }

    @Test
    void approveAboveClaimedAmountIsRejectedAndStateUnchanged() {
        Claim claim = underReview("1000.00");

        assertThatThrownBy(() -> claim.approve(new BigDecimal("1000.01"), "adj-1", NOW))
                .isInstanceOf(BusinessRuleViolationException.class)
                .extracting("code").isEqualTo("APPROVED_AMOUNT_EXCEEDS_CLAIMED");
        assertThat(claim.getStatus()).isEqualTo(ClaimStatus.UNDER_REVIEW);
    }

    @Test
    void cannotSubmitTwice() {
        Claim claim = Claim.newDraft("u1", NOW);
        claim.submit("POL-1", LocalDate.of(2026, 11, 1), BigDecimal.TEN, NOW);

        assertThatThrownBy(() -> claim.submit("POL-1", LocalDate.of(2026, 11, 1), BigDecimal.TEN, NOW))
                .isInstanceOf(ActionNotAllowedException.class);
    }

    @Test
    void addEvidenceIgnoresDuplicatesAndKeepsStatus() {
        Claim claim = Claim.newDraft("u1", NOW);
        claim.addEvidence(List.of("f1", "f2"), NOW);
        claim.addEvidence(List.of("f2", "f3"), NOW);

        assertThat(claim.getEvidenceFileIds()).containsExactly("f1", "f2", "f3");
        assertThat(claim.getStatus()).isEqualTo(ClaimStatus.DRAFT);
    }

    @Test
    void cannotAddEvidenceOnceUnderReview() {
        Claim claim = underReview("10");

        assertThatThrownBy(() -> claim.addEvidence(List.of("f1"), NOW))
                .isInstanceOf(ActionNotAllowedException.class);
    }

    @Test
    void rejectRecordsReasonAndReviewer() {
        Claim claim = underReview("10");

        claim.reject("not covered", "adj-2", NOW);

        assertThat(claim.getStatus()).isEqualTo(ClaimStatus.REJECTED);
        assertThat(claim.getRejectReason()).isEqualTo("not covered");
        assertThat(claim.getReviewerId()).isEqualTo("adj-2");
    }
}
