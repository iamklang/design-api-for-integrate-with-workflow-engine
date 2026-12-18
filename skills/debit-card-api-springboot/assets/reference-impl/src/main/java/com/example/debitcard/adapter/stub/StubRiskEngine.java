package com.example.debitcard.adapter.stub;

import com.example.debitcard.application.port.RiskEngine;
import com.example.debitcard.domain.RiskLevel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Deterministic stand-in for the bank's risk engine, for tests and the conformance run only
 * (debitcard.stubs.enabled=true). The customer id (token `sub`) picks the behaviour:
 * contains "high" -> HIGH, "medium" -> MEDIUM, "slow" -> always slower than the budget,
 * "flaky" -> the first call per customer is too slow and later calls are fine, "lag" -> 1.5 s then LOW.
 */
@Component
@ConditionalOnProperty("debitcard.stubs.enabled")
class StubRiskEngine implements RiskEngine {

    static final String RULE_SET = "RISK-2026.2";
    private final Set<String> flakySeen = ConcurrentHashMap.newKeySet();

    @Override
    public RiskAssessment assess(String customerId) {
        if (customerId.contains("slow") || (customerId.contains("flaky") && flakySeen.add(customerId))) {
            sleep(10_000);
        }
        if (customerId.contains("lag")) {
            sleep(1_500);
        }
        RiskLevel level = customerId.contains("high") ? RiskLevel.HIGH
                : customerId.contains("medium") ? RiskLevel.MEDIUM : RiskLevel.LOW;
        return new RiskAssessment(level, RULE_SET);
    }

    static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        }
    }
}
