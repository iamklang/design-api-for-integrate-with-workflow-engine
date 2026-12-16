package com.example.claims.api;

import com.example.claims.domain.Role;

/**
 * Who is calling. In this POC it comes from X-User-Id / X-User-Role headers;
 * in production it must come from the verified JWT (Spring Security), never from client headers.
 */
public record Caller(String userId, Role role) {
}
