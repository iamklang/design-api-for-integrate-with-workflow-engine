package com.example.debitcard.application.handler;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VerifyDopaHandlerTest {
    @Test
    void masksCitizenIdLikeTheSpec() {
        assertThat(VerifyDopaHandler.maskCitizenId("1103700123458")).isEqualTo("x-xxxx-xxxxx-45-8");
    }
}
