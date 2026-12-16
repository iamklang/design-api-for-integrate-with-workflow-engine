package com.example.claims.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class ClaimActionTest {

    @ParameterizedTest(name = "{0} as {1} -> {2}")
    @CsvSource(delimiter = ';', value = {
            "DRAFT;        CLAIMANT; SUBMIT_CLAIM,ADD_EVIDENCE",
            "DRAFT;        ADJUSTER; ''",
            "SUBMITTED;    CLAIMANT; ADD_EVIDENCE",
            "SUBMITTED;    ADJUSTER; START_REVIEW",
            "UNDER_REVIEW; CLAIMANT; ''",
            "UNDER_REVIEW; ADJUSTER; APPROVE,REJECT",
            "APPROVED;     CLAIMANT; ''",
            "APPROVED;     ADJUSTER; ''",
            "REJECTED;     CLAIMANT; ''",
            "REJECTED;     ADJUSTER; ''"
    })
    void availableActionsPerStatusAndRole(ClaimStatus status, Role role, String expected) {
        Set<ClaimAction> expectedActions = expected.isBlank()
                ? EnumSet.noneOf(ClaimAction.class)
                : Arrays.stream(expected.split(",")).map(ClaimAction::valueOf).collect(Collectors.toSet());

        assertThat(ClaimAction.availableFor(status, role)).isEqualTo(expectedActions);
    }

    @Test
    void finalStatesHaveNoActions() {
        for (ClaimStatus status : ClaimStatus.values()) {
            if (status.isFinal()) {
                assertThat(ClaimAction.availableFor(status, Role.CLAIMANT)).isEmpty();
                assertThat(ClaimAction.availableFor(status, Role.ADJUSTER)).isEmpty();
            }
        }
    }
}
