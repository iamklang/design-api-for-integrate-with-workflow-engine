package com.example.merchant.application;

import com.example.merchant.application.command.WithdrawData;
import com.example.merchant.domain.ActionType;
import com.example.merchant.domain.MerchantOnboarding;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActionHandlerRegistryTest {

    @Test
    void failsAtStartupWhenAnActionHasNoHandler() {
        assertThatThrownBy(() -> new ActionHandlerRegistry(List.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("No handler for actions [SUBMIT_BUSINESS_INFO");
    }

    @Test
    void failsAtStartupWhenAnActionHasTwoHandlers() {
        assertThatThrownBy(() -> new ActionHandlerRegistry(List.of(new FakeWithdraw(), new FakeWithdraw())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("Two handlers for WITHDRAW");
    }

    @Test
    void versionPreconditionUsesStrongComparison() {
        assertThat(VersionPrecondition.parseIfMatch("\"3\"").matches(3)).isTrue();
        assertThat(VersionPrecondition.parseIfMatch("W/\"3\"").matches(3)).isFalse();
        assertThat(VersionPrecondition.parseIfMatch("\"2\", \"3\"").matches(3)).isTrue();
        assertThat(VersionPrecondition.parseIfMatch("*").matches(42)).isTrue();
        assertThat(VersionPrecondition.parseIfMatch("\"abc\"").matches(0)).isFalse();
    }

    static class FakeWithdraw implements ActionHandler<WithdrawData> {
        public ActionType action() { return ActionType.WITHDRAW; }
        public Class<WithdrawData> dataType() { return WithdrawData.class; }
        public Set<String> allowedRoles() { return Set.of(Roles.MERCHANT); }
        public Map<String, Object> handle(MerchantOnboarding o, WithdrawData d, Actor a) { return Map.of(); }
    }
}
