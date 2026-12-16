package com.example.merchant.application;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class RequestFingerprintTest {

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final RequestFingerprint fp = new RequestFingerprint(mapper);

    @Test
    void ignoresKeyOrderAtEveryLevel() {
        String a = fp.of(mapper.readTree("{\"action\":\"X\",\"data\":{\"a\":1,\"b\":{\"c\":1,\"d\":2}}}"));
        String b = fp.of(mapper.readTree("{\"data\":{\"b\":{\"d\":2,\"c\":1},\"a\":1},\"action\":\"X\"}"));
        assertThat(a).isEqualTo(b);
    }

    @Test
    void changesWhenAValueChanges() {
        assertThat(fp.of(mapper.readTree("{\"a\":1}"))).isNotEqualTo(fp.of(mapper.readTree("{\"a\":2}")));
    }

    @Test
    void changesWhenOnlyTheActionChanges() {
        assertThat(fp.of(mapper.readTree("{\"action\":\"WITHDRAW\",\"data\":{}}")))
                .isNotEqualTo(fp.of(mapper.readTree("{\"action\":\"SUBMIT\",\"data\":{}}")));
    }
}
