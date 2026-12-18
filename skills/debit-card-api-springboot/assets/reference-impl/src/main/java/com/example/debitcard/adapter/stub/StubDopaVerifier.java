package com.example.debitcard.adapter.stub;

import com.example.debitcard.application.port.DopaVerifier;
import com.example.debitcard.domain.DopaResult;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Stand-in for DOPA (tests and conformance only). laserCode JT0000000000 -> NOT_MATCHED;
 * a laserCode starting with "SL" -> slower than the budget; anything else -> MATCHED.
 */
@Component
@ConditionalOnProperty("debitcard.stubs.enabled")
class StubDopaVerifier implements DopaVerifier {

    @Override
    public DopaOutcome verify(DopaCheck check) {
        if (check.laserCode().startsWith("SL")) {
            StubRiskEngine.sleep(10_000);
        }
        if (check.laserCode().equals("JT0000000000")) {
            return new DopaOutcome(DopaResult.NOT_MATCHED, null);
        }
        return new DopaOutcome(DopaResult.MATCHED, null);
    }
}
