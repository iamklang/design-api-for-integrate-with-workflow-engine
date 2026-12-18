package com.example.debitcard.api;

import com.example.debitcard.application.Actor;
import com.example.debitcard.application.DebitCardProperties;
import com.example.debitcard.application.UnknownClientException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Token -> Actor. The channel comes from the OAuth client (`client_id`, else `azp`), never from the request. */
@Component
class ActorResolver {

    private final Map<String, String> channels;

    ActorResolver(DebitCardProperties properties) {
        this.channels = properties.channels() == null ? Map.of() : properties.channels();
    }

    Actor resolve(JwtAuthenticationToken auth) {
        Jwt jwt = auth.getToken();
        String client = jwt.hasClaim("client_id") ? jwt.getClaimAsString("client_id") : jwt.getClaimAsString("azp");
        String channel = client == null ? null : channels.get(client);
        if (channel == null) {
            throw new UnknownClientException();
        }
        Set<String> roles = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring(5))
                .collect(Collectors.toUnmodifiableSet());
        return new Actor(jwt.getSubject(), roles, channel, jwt.getClaimAsString("acr"),
                jwt.hasClaim("auth_time") ? jwt.getClaimAsInstant("auth_time") : null);
    }
}
