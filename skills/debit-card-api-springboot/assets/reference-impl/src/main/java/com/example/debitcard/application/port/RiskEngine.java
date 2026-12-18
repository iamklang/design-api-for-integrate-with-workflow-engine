package com.example.debitcard.application.port;

import com.example.debitcard.domain.RiskLevel;

/** Bank risk engine: computes the risk level from the customer profile. Must have no side effects. */
public interface RiskEngine {

    record RiskAssessment(RiskLevel level, String ruleSetVersion) {
    }

    RiskAssessment assess(String customerId);
}
