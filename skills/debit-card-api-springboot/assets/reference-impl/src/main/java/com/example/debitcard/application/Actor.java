package com.example.debitcard.application;

import java.time.Instant;
import java.util.Set;

/**
 * The caller, taken from the access token: `sub`, roles, the channel of the OAuth client, and the
 * `acr` / `auth_time` claims used by the step-up rule (RFC 9470, OpenID Connect Core §2).
 */
public record Actor(String customerId, Set<String> roles, String channel, String acr, Instant authTime) {

    public boolean hasAnyRole(Set<String> wanted) {
        return roles.stream().anyMatch(wanted::contains);
    }
}
