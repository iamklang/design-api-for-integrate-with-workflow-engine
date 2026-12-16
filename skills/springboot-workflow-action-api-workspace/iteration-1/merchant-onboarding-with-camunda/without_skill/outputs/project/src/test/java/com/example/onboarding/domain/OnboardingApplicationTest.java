package com.example.onboarding.domain;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OnboardingApplicationTest {

    private static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-01T01:00:00Z");

    private static OnboardingApplication draft() {
        return OnboardingApplication.open("merchant-a", T0);
    }

    private static OnboardingApplication complete() {
        OnboardingApplication app = draft();
        app.provideBusinessInfo("Shop A", "0105551234567", T0);
        app.provideBankAccount("014", "1234567890", T0);
        app.provideKycDocuments(List.of("doc-1"), T0);
        return app;
    }

    private static OnboardingApplication submitted() {
        OnboardingApplication app = complete();
        app.submit(true, T1);
        return app;
    }

    @Test
    void newApplicationIsDraftWithNoStepsCompleted() {
        OnboardingApplication app = draft();

        assertThat(app.getId()).isNotNull();
        assertThat(app.getMerchantId()).isEqualTo("merchant-a");
        assertThat(app.getStatus()).isEqualTo(ApplicationStatus.DRAFT);
        assertThat(app.completedSteps()).isEmpty();
        assertThat(app.missingSteps()).containsExactlyInAnyOrder(OnboardingStep.values());
        assertThat(app.getCreatedAt()).isEqualTo(T0);
    }

    @Nested
    class Steps {

        @Test
        void stepsCompleteInOrder() {
            OnboardingApplication app = draft();

            app.provideBusinessInfo("Shop A", "0105551234567", T0);
            assertThat(app.completedSteps()).containsExactly(OnboardingStep.BUSINESS_INFO);

            app.provideBankAccount("014", "1234567890", T0);
            assertThat(app.completedSteps()).containsExactly(OnboardingStep.BUSINESS_INFO, OnboardingStep.BANK_ACCOUNT);

            app.provideKycDocuments(List.of("doc-1", "doc-2"), T1);
            assertThat(app.completedSteps()).containsExactly(OnboardingStep.values());
            assertThat(app.getUpdatedAt()).isEqualTo(T1);
        }

        @Test
        void bankAccountBeforeBusinessInfoIsRejected() {
            OnboardingApplication app = draft();

            assertThatThrownBy(() -> app.provideBankAccount("014", "1234567890", T0))
                    .isInstanceOf(InvalidStateTransitionException.class)
                    .extracting(e -> ((InvalidStateTransitionException) e).code())
                    .isEqualTo("STEP_OUT_OF_ORDER");
        }

        @Test
        void kycBeforeBankAccountIsRejected() {
            OnboardingApplication app = draft();
            app.provideBusinessInfo("Shop A", "0105551234567", T0);

            assertThatThrownBy(() -> app.provideKycDocuments(List.of("doc-1"), T0))
                    .isInstanceOf(InvalidStateTransitionException.class)
                    .hasMessageContaining("BANK_ACCOUNT");
        }

        @Test
        void earlierStepCanBeCorrectedWhileDraft() {
            OnboardingApplication app = complete();

            app.provideBusinessInfo("Shop A (renamed)", "0105551234567", T1);

            assertThat(app.getBusinessName()).isEqualTo("Shop A (renamed)");
            assertThat(app.completedSteps()).containsExactly(OnboardingStep.values());
        }

        @Test
        void kycDocumentsAreDeduplicatedKeepingOrderAndReplacedOnResend() {
            OnboardingApplication app = complete();

            app.provideKycDocuments(List.of("doc-2", "doc-1", "doc-2"), T1);
            assertThat(app.getKycDocumentIds()).containsExactly("doc-2", "doc-1");

            app.provideKycDocuments(List.of("doc-9"), T1);
            assertThat(app.getKycDocumentIds()).containsExactly("doc-9");
        }

        @Test
        void emptyKycDocumentsAreRejected() {
            OnboardingApplication app = complete();

            assertThatThrownBy(() -> app.provideKycDocuments(List.of(), T0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> app.provideKycDocuments(null, T0)).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void stepsAreNotAllowedAfterSubmit() {
            OnboardingApplication app = submitted();

            assertThatThrownBy(() -> app.provideBusinessInfo("X", "0105551234567", T1))
                    .isInstanceOf(InvalidStateTransitionException.class)
                    .hasMessageContaining("SUBMITTED");
        }
    }

    @Nested
    class Submit {

        @Test
        void completeApplicationWithAcceptedTermsIsSubmitted() {
            OnboardingApplication app = complete();

            app.submit(true, T1);

            assertThat(app.getStatus()).isEqualTo(ApplicationStatus.SUBMITTED);
            assertThat(app.getSubmittedAt()).isEqualTo(T1);
            assertThat(app.getTermsAcceptedAt()).isEqualTo(T1);
        }

        @Test
        void incompleteApplicationCannotBeSubmitted() {
            OnboardingApplication app = draft();
            app.provideBusinessInfo("Shop A", "0105551234567", T0);

            assertThatThrownBy(() -> app.submit(true, T1))
                    .isInstanceOf(InvalidStateTransitionException.class)
                    .hasMessageContaining("BANK_ACCOUNT")
                    .hasMessageContaining("KYC_DOCUMENTS")
                    .extracting(e -> ((InvalidStateTransitionException) e).code())
                    .isEqualTo("APPLICATION_INCOMPLETE");
            assertThat(app.getStatus()).isEqualTo(ApplicationStatus.DRAFT);
        }

        @Test
        void termsMustBeAccepted() {
            OnboardingApplication app = complete();

            assertThatThrownBy(() -> app.submit(false, T1))
                    .isInstanceOf(InvalidStateTransitionException.class)
                    .extracting(e -> ((InvalidStateTransitionException) e).code())
                    .isEqualTo("TERMS_NOT_ACCEPTED");
            assertThat(app.getStatus()).isEqualTo(ApplicationStatus.DRAFT);
        }

        @Test
        void cannotSubmitTwice() {
            OnboardingApplication app = submitted();

            assertThatThrownBy(() -> app.submit(true, T1)).isInstanceOf(InvalidStateTransitionException.class);
        }
    }

    @Nested
    class Withdraw {

        @Test
        void draftCanBeWithdrawn() {
            OnboardingApplication app = draft();

            app.withdraw(T1);

            assertThat(app.getStatus()).isEqualTo(ApplicationStatus.WITHDRAWN);
            assertThat(app.getWithdrawnAt()).isEqualTo(T1);
        }

        @Test
        void submittedApplicationCannotBeWithdrawn() {
            OnboardingApplication app = submitted();

            assertThatThrownBy(() -> app.withdraw(T1)).isInstanceOf(InvalidStateTransitionException.class);
            assertThat(app.getStatus()).isEqualTo(ApplicationStatus.SUBMITTED);
        }

        @Test
        void withdrawnIsTerminal() {
            OnboardingApplication app = draft();
            app.withdraw(T1);

            assertThatThrownBy(() -> app.provideBusinessInfo("Shop", "0105551234567", T1))
                    .isInstanceOf(InvalidStateTransitionException.class);
            assertThatThrownBy(() -> app.withdraw(T1)).isInstanceOf(InvalidStateTransitionException.class);
            assertThatThrownBy(() -> app.reject("reviewer-1", "x", T1)).isInstanceOf(InvalidStateTransitionException.class);
        }
    }

    @Nested
    class Reject {

        @Test
        void submittedApplicationCanBeRejectedWithReason() {
            OnboardingApplication app = submitted();

            app.reject("reviewer-1", "Bank account name mismatch", T1);

            assertThat(app.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
            assertThat(app.getRejectedBy()).isEqualTo("reviewer-1");
            assertThat(app.getRejectReason()).isEqualTo("Bank account name mismatch");
            assertThat(app.getRejectedAt()).isEqualTo(T1);
        }

        @Test
        void draftCannotBeRejected() {
            OnboardingApplication app = complete();

            assertThatThrownBy(() -> app.reject("reviewer-1", "reason", T1))
                    .isInstanceOf(InvalidStateTransitionException.class);
        }

        @Test
        void reasonIsRequired() {
            OnboardingApplication app = submitted();

            assertThatThrownBy(() -> app.reject("reviewer-1", " ", T1)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> app.reject("reviewer-1", null, T1)).isInstanceOf(IllegalArgumentException.class);
            assertThat(app.getStatus()).isEqualTo(ApplicationStatus.SUBMITTED);
        }

        @Test
        void rejectedIsTerminal() {
            OnboardingApplication app = submitted();
            app.reject("reviewer-1", "reason", T1);

            assertThatThrownBy(() -> app.reject("reviewer-1", "again", T1)).isInstanceOf(InvalidStateTransitionException.class);
            assertThatThrownBy(() -> app.withdraw(T1)).isInstanceOf(InvalidStateTransitionException.class);
        }
    }

    @Nested
    class AllowedActions {

        @Test
        void newDraftAllowsOnlyFirstStepAndWithdrawForMerchant() {
            assertThat(draft().allowedActions(Role.MERCHANT))
                    .containsExactlyInAnyOrder(ActionType.BUSINESS_INFO, ActionType.WITHDRAW);
            assertThat(draft().allowedActions(Role.REVIEWER)).isEmpty();
        }

        @Test
        void completeDraftAllowsSubmit() {
            assertThat(complete().allowedActions(Role.MERCHANT)).containsExactlyInAnyOrder(
                    ActionType.BUSINESS_INFO, ActionType.BANK_ACCOUNT, ActionType.KYC_DOCUMENTS,
                    ActionType.SUBMIT, ActionType.WITHDRAW);
        }

        @Test
        void submittedAllowsOnlyRejectForReviewer() {
            assertThat(submitted().allowedActions(Role.MERCHANT)).isEmpty();
            assertThat(submitted().allowedActions(Role.REVIEWER)).containsExactly(ActionType.REJECT);
        }
    }
}
