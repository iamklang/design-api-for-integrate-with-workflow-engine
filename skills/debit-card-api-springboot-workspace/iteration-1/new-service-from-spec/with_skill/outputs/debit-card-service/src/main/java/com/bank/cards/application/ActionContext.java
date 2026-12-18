package com.bank.cards.application;

import com.bank.cards.domain.Evidence;

import java.time.Instant;

/** What the server records about one call: who, through which channel, which request, when. */
public record ActionContext(Actor actor, String requestId, Instant now) {

    public Evidence evidence() {
        return new Evidence(actor.channel(), actor.customerId(), requestId);
    }
}
