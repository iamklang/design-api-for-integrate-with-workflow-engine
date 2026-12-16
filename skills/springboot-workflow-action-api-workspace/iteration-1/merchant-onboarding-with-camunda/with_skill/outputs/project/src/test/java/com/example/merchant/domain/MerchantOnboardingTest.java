package com.example.merchant.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MerchantOnboardingTest {

    private final MerchantOnboarding o = MerchantOnboarding.open(UUID.randomUUID(), "shop-owner");

    private void fillAllSteps() {
        o.submitBusinessInfo("Khao Man Gai Shop", "0105556000001");
        o.submitBankAccount("004", "1234567890");
        o.submitKycDocuments(List.of("doc-1"));
    }

    @Test
    void walksTheHappyPathToSubmitted() {
        fillAllSteps();
        o.submit(Instant.EPOCH);
        assertThat(o.getStatus()).isEqualTo(OnboardingStatus.SUBMITTED);
        assertThat(o.getSubmittedAt()).isEqualTo(Instant.EPOCH);
        assertThat(o.availableActions()).containsExactly(ActionType.REJECT);
    }

    @Test
    void rejectsSkippingAStep() {
        assertThatThrownBy(() -> o.submitBankAccount("004", "1234567890"))
                .isInstanceOf(ActionNotAllowedException.class)
                .hasMessage("Action SUBMIT_BANK_ACCOUNT is not allowed when status is DRAFT");
        assertThat(o.getStatus()).isEqualTo(OnboardingStatus.DRAFT);
    }

    @Test
    void cannotSubmitBeforeKycDocuments() {
        o.submitBusinessInfo("Shop", "0105556000001");
        o.submitBankAccount("004", "1234567890");
        assertThatThrownBy(() -> o.submit(Instant.EPOCH)).isInstanceOf(ActionNotAllowedException.class);
    }

    @Test
    void allowsResubmittingTheCurrentStep() {
        o.submitBusinessInfo("Shop", "0105556000001");
        o.submitBusinessInfo("Shop 2", "0105556000002");
        assertThat(o.getShopName()).isEqualTo("Shop 2");
        assertThat(o.availableActions()).containsExactlyInAnyOrder(
                ActionType.SUBMIT_BUSINESS_INFO, ActionType.SUBMIT_BANK_ACCOUNT, ActionType.WITHDRAW);
    }

    @Test
    void kycResubmitReplacesTheList() {
        fillAllSteps();
        o.submitKycDocuments(List.of("doc-2", "doc-3"));
        assertThat(o.getKycDocumentIds()).containsExactly("doc-2", "doc-3");
    }

    @Test
    void withdrawIsAllowedBeforeSubmitOnlyAndIsTerminal() {
        fillAllSteps();
        o.withdraw("changed my mind");
        assertThat(o.getStatus()).isEqualTo(OnboardingStatus.WITHDRAWN);
        assertThat(o.getStatus().isTerminal()).isTrue();
        assertThat(o.availableActions()).isEmpty();
    }

    @Test
    void withdrawAfterSubmitIsNotAllowed() {
        fillAllSteps();
        o.submit(Instant.EPOCH);
        assertThatThrownBy(() -> o.withdraw(null))
                .isInstanceOf(ActionNotAllowedException.class)
                .hasMessage("Action WITHDRAW is not allowed when status is SUBMITTED");
    }

    @Test
    void rejectOnlyAfterSubmitAndRecordsReviewer() {
        assertThatThrownBy(() -> o.reject("rev", "no", Instant.EPOCH)).isInstanceOf(ActionNotAllowedException.class);
        fillAllSteps();
        o.submit(Instant.EPOCH);
        o.reject("reviewer-1", "registration number not found", Instant.EPOCH);
        assertThat(o.getStatus()).isEqualTo(OnboardingStatus.REJECTED);
        assertThat(o.getRejectedBy()).isEqualTo("reviewer-1");
        assertThat(o.getRejectReason()).isEqualTo("registration number not found");
        assertThat(o.availableActions()).isEmpty();
    }

    @Test
    void onlyMilestonesNotifyTheWorkflow() {
        assertThat(ActionType.values()).filteredOn(ActionType::notifiesWorkflow)
                .containsExactlyInAnyOrder(ActionType.SUBMIT, ActionType.REJECT);
    }
}
