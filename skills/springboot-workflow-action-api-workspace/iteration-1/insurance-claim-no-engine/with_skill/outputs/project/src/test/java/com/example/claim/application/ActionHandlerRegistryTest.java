package com.example.claim.application;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActionHandlerRegistryTest {

    @Test
    void failsAtStartupWhenAnActionHasNoHandler() {
        assertThatThrownBy(() -> new ActionHandlerRegistry(List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("No handler for actions [SUBMIT_CLAIM, ADD_EVIDENCE, START_REVIEW, APPROVE, REJECT]");
    }

    @Test
    void versionPreconditionUsesStrongComparison() {
        assertThat(VersionPrecondition.parseIfMatch("\"3\"").matches(3)).isTrue();
        assertThat(VersionPrecondition.parseIfMatch("W/\"3\"").matches(3)).isFalse();
        assertThat(VersionPrecondition.parseIfMatch("\"2\", \"3\"").matches(3)).isTrue();
        assertThat(VersionPrecondition.parseIfMatch("\"abc\"").matches(3)).isFalse();
        assertThat(VersionPrecondition.parseIfMatch("*").matches(42)).isTrue();
    }
}
