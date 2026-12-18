package com.example.debitcard.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 401 `unauthorized`: Spring's bearer entry point writes the RFC 6750 `WWW-Authenticate` challenge
 * (required on every 401, RFC 9110 §15.5.2); this adds the RFC 9457 body.
 */
@Component
class ProblemAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final BearerTokenAuthenticationEntryPoint bearer = new BearerTokenAuthenticationEntryPoint();
    private final Problems problems;

    ProblemAuthenticationEntryPoint(Problems problems) {
        this.problems = problems;
        bearer.setRealmName("debit-card");
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException e) throws IOException {
        bearer.commence(request, response, e);
        Problems.Rendered r = problems.of(ProblemType.UNAUTHORIZED, "Send a valid access token.", Map.of(),
                new org.springframework.http.HttpHeaders());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(r.body().getBytes(StandardCharsets.UTF_8));
    }
}
