package com.example.debitcard.application;

import com.example.debitcard.application.command.CancelData;
import com.example.debitcard.domain.ActionType;
import com.example.debitcard.domain.DebitCardApplication;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegistryAndHeadersTest {

    @Test
    void registryFailsFastWhenAnActionHasNoHandler() {
        ActionHandler<CancelData> cancel = new ActionHandler<>() {
            public ActionType action() { return ActionType.CANCEL; }
            public Class<CancelData> dataType() { return CancelData.class; }
            public void apply(DebitCardApplication a, CancelData d, Object e, ActionContext c) { }
        };
        assertThatThrownBy(() -> new ActionHandlerRegistry(List.of(cancel)))
                .hasMessageContaining("No handler for actions");
        assertThatThrownBy(() -> new ActionHandlerRegistry(List.of(cancel, cancel)))
                .hasMessageContaining("Two handlers");
    }

    @Test
    void idempotencyKeyMustBeAQuotedStructuredFieldString() {
        assertThat(IdempotencyKeyHeader.parse("\"0b6b2f6e-6a1d-4d0c-8c1e-6f3f2d1a9b77\"")).isEqualTo("0b6b2f6e-6a1d-4d0c-8c1e-6f3f2d1a9b77");
        assertThatThrownBy(() -> IdempotencyKeyHeader.parse(null)).isInstanceOf(IdempotencyKeyMissingException.class);
        assertThatThrownBy(() -> IdempotencyKeyHeader.parse("0b6b2f6e-6a1d")).isInstanceOf(InvalidIdempotencyKeyException.class);
        assertThatThrownBy(() -> IdempotencyKeyHeader.parse("\"short\"")).isInstanceOf(InvalidIdempotencyKeyException.class);
    }

    @Test
    void ifMatchUsesStrongComparison() {
        assertThat(IfMatch.parse("\"3\"").matches(3)).isTrue();
        assertThat(IfMatch.parse("W/\"3\"").matches(3)).isFalse();
        assertThat(IfMatch.parse("\"2\", \"3\"").matches(3)).isTrue();
        assertThat(IfMatch.parse("*").matches(42)).isTrue();
        assertThatThrownBy(() -> IfMatch.parse(" ")).isInstanceOf(PreconditionRequiredException.class);
    }
}
