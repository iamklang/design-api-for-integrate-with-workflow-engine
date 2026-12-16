package com.example.claims.api;

import com.example.claims.domain.ClaimAction;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Body of POST /claims/{id}/actions. The "action" field selects the payload type,
 * so each action declares and validates only its own fields.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "action")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ClaimActionRequest.SubmitClaim.class, name = "SUBMIT_CLAIM"),
        @JsonSubTypes.Type(value = ClaimActionRequest.AddEvidence.class, name = "ADD_EVIDENCE"),
        @JsonSubTypes.Type(value = ClaimActionRequest.StartReview.class, name = "START_REVIEW"),
        @JsonSubTypes.Type(value = ClaimActionRequest.Approve.class, name = "APPROVE"),
        @JsonSubTypes.Type(value = ClaimActionRequest.Reject.class, name = "REJECT")
})
public sealed interface ClaimActionRequest {

    @JsonIgnore
    ClaimAction type();

    record SubmitClaim(
            @NotBlank @Size(max = 50) String policyNumber,
            @NotNull @Past LocalDate incidentDate,
            @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal amount
    ) implements ClaimActionRequest {
        @Override
        public ClaimAction type() { return ClaimAction.SUBMIT_CLAIM; }
    }

    record AddEvidence(
            @NotEmpty @Size(max = 20) List<@NotBlank @Size(max = 100) String> fileIds
    ) implements ClaimActionRequest {
        @Override
        public ClaimAction type() { return ClaimAction.ADD_EVIDENCE; }
    }

    record StartReview() implements ClaimActionRequest {
        @Override
        public ClaimAction type() { return ClaimAction.START_REVIEW; }
    }

    record Approve(
            @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal approvedAmount
    ) implements ClaimActionRequest {
        @Override
        public ClaimAction type() { return ClaimAction.APPROVE; }
    }

    record Reject(
            @NotBlank @Size(max = 1000) String reason
    ) implements ClaimActionRequest {
        @Override
        public ClaimAction type() { return ClaimAction.REJECT; }
    }
}
