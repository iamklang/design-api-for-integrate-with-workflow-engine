package com.example.onboarding.api;

import com.example.onboarding.domain.ActionType;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Body of {@code POST /api/onboarding-applications/{id}/actions}. The {@code action} field selects the
 * concrete type, so each action carries (and validates) only its own fields.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "action")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ActionRequest.BusinessInfo.class, name = "BUSINESS_INFO"),
        @JsonSubTypes.Type(value = ActionRequest.BankAccount.class, name = "BANK_ACCOUNT"),
        @JsonSubTypes.Type(value = ActionRequest.KycDocuments.class, name = "KYC_DOCUMENTS"),
        @JsonSubTypes.Type(value = ActionRequest.Submit.class, name = "SUBMIT"),
        @JsonSubTypes.Type(value = ActionRequest.Withdraw.class, name = "WITHDRAW"),
        @JsonSubTypes.Type(value = ActionRequest.Reject.class, name = "REJECT")
})
public sealed interface ActionRequest {

    ActionType type();

    record BusinessInfo(
            @NotBlank @Size(max = 200) String businessName,
            @NotNull @Pattern(regexp = "\\d{13}", message = "must be exactly 13 digits") String registrationNumber
    ) implements ActionRequest {
        @Override
        public ActionType type() {
            return ActionType.BUSINESS_INFO;
        }
    }

    record BankAccount(
            @NotNull @Pattern(regexp = "\\d{3}", message = "must be a 3-digit bank code") String bankCode,
            @NotNull @Pattern(regexp = "\\d{10,12}", message = "must be 10 to 12 digits") String accountNumber
    ) implements ActionRequest {
        @Override
        public ActionType type() {
            return ActionType.BANK_ACCOUNT;
        }
    }

    record KycDocuments(
            @NotEmpty @Size(max = 20) List<@NotBlank @Size(max = 100) String> documentIds
    ) implements ActionRequest {
        @Override
        public ActionType type() {
            return ActionType.KYC_DOCUMENTS;
        }
    }

    record Submit(
            @NotNull @AssertTrue(message = "terms and conditions must be accepted") Boolean termsAccepted
    ) implements ActionRequest {
        @Override
        public ActionType type() {
            return ActionType.SUBMIT;
        }
    }

    record Withdraw() implements ActionRequest {
        @Override
        public ActionType type() {
            return ActionType.WITHDRAW;
        }
    }

    record Reject(
            @NotBlank @Size(max = 1000) String reason
    ) implements ActionRequest {
        @Override
        public ActionType type() {
            return ActionType.REJECT;
        }
    }
}
