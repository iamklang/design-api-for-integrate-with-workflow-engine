package com.example.loan.application;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActionHandlerRegistryTest {

    @Test
    void failsAtStartupWhenAnActionHasNoHandler() {
        assertThatThrownBy(() -> new ActionHandlerRegistry(List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("No handler for actions [SUBMIT_PERSONAL_INFO");
    }

    @Test
    void versionPreconditionUsesStrongComparison() {
        org.assertj.core.api.Assertions.assertThat(VersionPrecondition.parseIfMatch("\"3\"").matches(3)).isTrue();
        org.assertj.core.api.Assertions.assertThat(VersionPrecondition.parseIfMatch("W/\"3\"").matches(3)).isFalse();
        org.assertj.core.api.Assertions.assertThat(VersionPrecondition.parseIfMatch("\"2\", \"3\"").matches(3)).isTrue();
        org.assertj.core.api.Assertions.assertThat(VersionPrecondition.parseIfMatch("*").matches(42)).isTrue();
    }
}
