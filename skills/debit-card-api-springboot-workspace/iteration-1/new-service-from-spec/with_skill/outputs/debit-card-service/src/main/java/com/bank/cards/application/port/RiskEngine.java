package com.bank.cards.application.port;

import com.bank.cards.domain.RiskLevel;

/** Bank risk engine: computes the risk level from the customer profile. Must have no side effects. */
public interface RiskEngine {

    record RiskAssessment(RiskLevel level, String ruleSetVersion) {
    }

    RiskAssessment assess(String customerId);
}
