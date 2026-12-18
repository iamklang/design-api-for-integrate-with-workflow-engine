package com.example.debitcard.application.command;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ThaiCitizenIdTest {
    @Test
    void checksTheCheckDigit() {
        assertThat(ThaiCitizenId.Validator.isValidCitizenId("1103700123458")).isTrue();
        assertThat(ThaiCitizenId.Validator.isValidCitizenId("1103700123459")).isFalse();
    }

    @Test
    void dopaDataNeverPrintsItsValues() {
        VerifyDopaData d = new VerifyDopaData("1103700123458", "JT1234567890", "สมชาย", "ใจดี", java.time.LocalDate.of(1990, 5, 17));
        assertThat(d.toString()).doesNotContain("1103700123458", "JT1234567890", "สมชาย");
    }
}
