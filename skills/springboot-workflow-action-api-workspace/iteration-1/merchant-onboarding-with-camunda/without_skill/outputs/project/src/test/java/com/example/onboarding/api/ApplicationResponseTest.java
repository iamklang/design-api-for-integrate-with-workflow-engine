package com.example.onboarding.api;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicationResponseTest {

    @ParameterizedTest
    @CsvSource({
            "1234567890, ******7890",
            "123456789012, ********9012",
            "1234, 1234"
    })
    void accountNumberIsMaskedExceptLastFourDigits(String accountNumber, String expected) {
        assertThat(ApplicationResponse.mask(accountNumber)).isEqualTo(expected);
    }
}
