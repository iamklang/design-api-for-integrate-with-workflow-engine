package com.example.merchant.application;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.Optional;

/**
 * Stores the response of a successful action in the SAME transaction as the business change,
 * so "state changed" and "response remembered" commit or roll back together.
 * A concurrent request with the same key fails on the primary key at flush -> 409 (see ApiExceptionHandler).
 */
@Component
public class IdempotencyStore {

    private final EntityManager em;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public IdempotencyStore(EntityManager em, JsonMapper jsonMapper, Clock clock) {
        this.em = em;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    public Optional<MerchantOnboardingView> replay(String scopeKey, String requestHash) {
        IdempotencyRecord rec = em.find(IdempotencyRecord.class, scopeKey);
        if (rec == null) {
            return Optional.empty();
        }
        if (!rec.getRequestHash().equals(requestHash)) {
            throw new IdempotencyKeyReusedException();
        }
        return Optional.of(jsonMapper.readValue(rec.getResponseBody(), MerchantOnboardingView.class));
    }

    public void remember(String scopeKey, String requestHash, MerchantOnboardingView view) {
        em.persist(new IdempotencyRecord(scopeKey, requestHash, jsonMapper.writeValueAsString(view), clock.instant()));
        em.flush();
    }
}
